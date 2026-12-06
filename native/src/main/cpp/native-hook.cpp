#include <jni.h>
#include <string>
#include <map>
#include <set>
#include <mutex>
#include <vector>
#include <unistd.h>
#include <sys/socket.h>
#include <netinet/in.h>
#include <arpa/inet.h>
#include <android/log.h>
#include <shadowhook.h>

#define LOG_TAG "CronetHook"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

// --- Состояние для SOCKS5-обертки ---
static std::mutex g_fd_mutex;
static std::map<int, struct sockaddr_in> g_original_targets; // fd -> оригинальный адрес
static std::set<int> g_handshake_sent;                       // fd, которым уже отправлен SOCKS5 запрос
static std::set<int> g_handshake_swallowed;                  // fd, у которых уже проглочен ответ SOCKS5

// --- Оригинальные указатели на функции ---
typedef int (*connect_func_t)(int, const struct sockaddr *, socklen_t);
static connect_func_t orig_connect = nullptr;

typedef ssize_t (*send_func_t)(int, const void *, size_t, int);
static send_func_t orig_send = nullptr;

typedef ssize_t (*recv_func_t)(int, void *, size_t, int);
static recv_func_t orig_recv = nullptr;

// --- Перехват connect ---
int my_connect(int fd, const struct sockaddr *addr, socklen_t addrlen) {
    if (addr && addr->sa_family == AF_INET) {
        struct sockaddr_in *in_addr = (struct sockaddr_in *)addr;
        uint16_t port = ntohs(in_addr->sin_port);

        // Перехватываем только HTTP/HTTPS трафик (Cronet)
        if (port == 80 || port == 443) {
            std::lock_guard<std::mutex> lock(g_fd_mutex);
            g_original_targets[fd] = *in_addr; // Сохраняем оригинал для SOCKS5-запроса

            // Подменяем адрес на локальный SOCKS5-прокси ByeDPI
            struct sockaddr_in proxy_addr;
            memset(&proxy_addr, 0, sizeof(proxy_addr));
            proxy_addr.sin_family = AF_INET;
            proxy_addr.sin_port = htons(1080);
            inet_pton(AF_INET, "127.0.0.1", &proxy_addr.sin_addr);

            LOGI("Hooked connect: fd=%d, redirecting %s:%d to 127.0.0.1:1080", 
                 fd, inet_ntoa(in_addr->sin_addr), port);
            
            return orig_connect(fd, (struct sockaddr *)&proxy_addr, sizeof(proxy_addr));
        }
    }
    return orig_connect(fd, addr, addrlen);
}

// --- Перехват send (для инъекции SOCKS5 handshake) ---
ssize_t my_send(int fd, const void *buf, size_t len, int flags) {
    std::lock_guard<std::mutex> lock(g_fd_mutex);
    auto target_it = g_original_targets.find(fd);

    if (target_it != g_original_targets.end() && g_handshake_sent.find(fd) == g_handshake_sent.end()) {
        g_handshake_sent.insert(fd);
        struct sockaddr_in orig = target_it->second;

        // Формируем SOCKS5 CONNECT запрос:
        // VER(1) CMD(1) RSV(1) ATYP(1) DST.ADDR(4) DST.PORT(2) = 10 байт
        uint8_t socks5_req[10];
        socks5_req[0] = 0x05; // Version 5
        socks5_req[1] = 0x01; // Command: CONNECT
        socks5_req[2] = 0x00; // Reserved
        socks5_req[3] = 0x01; // Atyp: IPv4
        
        memcpy(&socks5_req[4], &orig.sin_addr.s_addr, 4);
        memcpy(&socks5_req[8], &orig.sin_port, 2);

        // Объединяем SOCKS5-запрос и оригинальные данные (например, ClientHello)
        std::vector<uint8_t> final_buf(10 + len);
        memcpy(final_buf.data(), socks5_req, 10);
        memcpy(final_buf.data() + 10, buf, len);

        LOGI("Injected SOCKS5 handshake for fd=%d, total size=%zu", fd, final_buf.size());
        return orig_send(fd, final_buf.data(), final_buf.size(), flags);
    }

    return orig_send(fd, buf, len, flags);
}

// --- Перехват recv (для скрытия SOCKS5 ответа от приложения) ---
ssize_t my_recv(int fd, void *buf, size_t len, int flags) {
    ssize_t ret = orig_recv(fd, buf, len, flags);

    if (ret > 0) {
        std::lock_guard<std::mutex> lock(g_fd_mutex);
        auto target_it = g_original_targets.find(fd);
        
        if (target_it != g_original_targets.end() && g_handshake_swallowed.find(fd) == g_handshake_swallowed.end()) {
            // Ожидаем ответ SOCKS5: 05 00 00 01 [IP:4] [PORT:2] = 10 байт
            if (ret >= 10) {
                uint8_t *resp = (uint8_t *)buf;
                if (resp[0] == 0x05 && resp[1] == 0x00) {
                    // Успешный ответ. Сдвигаем буфер влево на 10 байт, скрывая ответ прокси от Cronet
                    memmove(buf, (char *)buf + 10, ret - 10);
                    g_handshake_swallowed.insert(fd);
                    LOGI("Swallowed SOCKS5 response for fd=%d, returning %zd bytes of real data", fd, ret - 10);
                    return ret - 10;
                }
            }
            // Если пришло меньше 10 байт или ответ невалидный, 
            // в упрощенной модели мы всё равно помечаем как обработанный, 
            // чтобы не зациклиться. В production можно добавить state machine.
            g_handshake_swallowed.insert(fd);
        }
    }
    return ret;
}

// --- Инициализация хуков ---
extern "C" JNIEXPORT void JNICALL
Java_com_revanced_patches_youtube_network_dpi_ByeDpiNative_initHooks(JNIEnv *env, jobject thiz) {
    LOGI("Initializing ShadowHook...");
    
    int ret = shadowhook_init(SHADOWHOOK_MODE_SHARED, true);
    if (ret != 0) {
        LOGE("ShadowHook init failed: %d", ret);
        return;
    }

    // Хукаем connect
    orig_connect = (connect_func_t)shadowhook_hook_sym_name(
        "libc.so", "connect", (void *)my_connect, nullptr);
    
    // Хукаем send
    orig_send = (send_func_t)shadowhook_hook_sym_name(
        "libc.so", "send", (void *)my_send, nullptr);

    // Хукаем recv
    orig_recv = (recv_func_t)shadowhook_hook_sym_name(
        "libc.so", "recv", (void *)my_recv, nullptr);

    if (orig_connect && orig_send && orig_recv) {
        LOGI("All network hooks installed successfully.");
    } else {
        LOGE("Failed to install one or more hooks.");
    }
}