#include <jni.h>
#include <sys/socket.h>
#include <sys/un.h>
#include <netinet/in.h>
#include <arpa/inet.h>
#include <unistd.h>
#include <errno.h>
#include <poll.h>
#include <dlfcn.h>
#include <string.h>
#include <android/log.h>
#include <shadowhook.h>

#define LOG_TAG "CronetHook"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO,  LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

typedef int (*connect_t)(int, const struct sockaddr *, socklen_t);
static connect_t orig_connect = nullptr;

// --- блокирующие send/recv с poll() (работают и для O_NONBLOCK сокетов Cronet) ---
static int send_all(int fd, const void *buf, size_t n) {
    const uint8_t *p = (const uint8_t *)buf;
    while (n) {
        struct pollfd pf = { fd, POLLOUT, 0 };
        if (poll(&pf, 1, 5000) <= 0) return -1;
        ssize_t w = send(fd, p, n, MSG_NOSIGNAL);
        if (w < 0) { if (errno == EINTR || errno == EAGAIN) continue; return -1; }
        p += w; n -= (size_t)w;
    }
    return 0;
}
static int recv_all(int fd, void *buf, size_t n) {
    uint8_t *p = (uint8_t *)buf;
    while (n) {
        struct pollfd pf = { fd, POLLIN, 0 };
        if (poll(&pf, 1, 5000) <= 0) return -1;
        ssize_t r = recv(fd, p, n, 0);
        if (r < 0) { if (errno == EINTR || errno == EAGAIN) continue; return -1; }
        if (r == 0) return -1;
        p += r; n -= (size_t)r;
    }
    return 0;
}

// --- полный корректный SOCKS5 handshake (greeting -> request -> reply) ---
static int socks5_handshake(int fd, const struct sockaddr *target) {
    const uint8_t greet[3] = { 0x05, 0x01, 0x00 };   // ver, 1 метод, NO AUTH
    if (send_all(fd, greet, 3) < 0) return -1;
    uint8_t r1[2];
    if (recv_all(fd, r1, 2) < 0) return -1;
    if (r1[0] != 0x05 || r1[1] != 0x00) return -1;   // сервер не принял NO AUTH

    uint8_t req[22];
    size_t reqlen;
    req[0] = 0x05; req[1] = 0x01; req[2] = 0x00;     // CONNECT, RSV
    if (target->sa_family == AF_INET) {
        const struct sockaddr_in *sa = (const struct sockaddr_in *)target;
        req[3] = 0x01;                               // ATYP IPv4
        memcpy(req + 4, &sa->sin_addr.s_addr, 4);
        memcpy(req + 8, &sa->sin_port, 2);
        reqlen = 10;
    } else if (target->sa_family == AF_INET6) {
        const struct sockaddr_in6 *sa = (const struct sockaddr_in6 *)target;
        req[3] = 0x04;                               // ATYP IPv6
        memcpy(req + 4, sa->sin6_addr.s6_addr, 16);
        memcpy(req + 20, &sa->sin6_port, 2);
        reqlen = 22;
    } else {
        return -1;
    }
    if (send_all(fd, req, reqlen) < 0) return -1;
    uint8_t r2[10];                                  // reply всегда 10 байт (IPv4/IPv6 bnd)
    if (recv_all(fd, r2, 10) < 0) return -1;
    if (r2[0] != 0x05 || r2[1] != 0x00) return -1;   // 0x00 = success
    return 0;
}

static inline uint16_t port_of(const struct sockaddr *a) {
    return (a->sa_family == AF_INET)
        ? ntohs(((const struct sockaddr_in *)a)->sin_port)
        : ntohs(((const struct sockaddr_in6 *)a)->sin6_port);
}

// --- хук connect: перехватываем ТОЛЬКО вызовы из libcronet.so ---
static int my_connect(int fd, const struct sockaddr *addr, socklen_t addrlen) {
    void *ra = __builtin_return_address(0);
    Dl_info info;
    bool from_cronet = ra && dladdr(ra, &info) && info.dli_fname
                       && strstr(info.dli_fname, "cronet");

    if (from_cronet && addr &&
        (addr->sa_family == AF_INET || addr->sa_family == AF_INET6)) {
        uint16_t port = port_of(addr);
        if (port == 80 || port == 443) {
            struct sockaddr_in proxy;
            memset(&proxy, 0, sizeof(proxy));
            proxy.sin_family = AF_INET;
            proxy.sin_port = htons(1080);
            inet_pton(AF_INET, "127.0.0.1", &proxy.sin_addr);

            int rc = orig_connect(fd, (struct sockaddr *)&proxy, sizeof(proxy));
            if (rc == 0 && socks5_handshake(fd, addr) == 0) {
                LOGI("connect redirected via SOCKS5 (port %u)", port);
                return 0;   // fd уже чистый туннель — Cronet шлёт ClientHello напрямую
            }
            // ByeDPI ещё не поднялся / прокси упал — НЕ ломаем трафик, уходим в прямой коннект
            LOGE("SOCKS5 path failed, fallback to direct connect");
            return orig_connect(fd, addr, addrlen);
        }
    }
    return orig_connect(fd, addr, addrlen);
}

extern "C" JNIEXPORT jint JNICALL
Java_com_revanced_patches_youtube_network_dpi_ByeDpiNative_initHooks(JNIEnv *, jobject) {
    int ret = shadowhook_init(SHADOWHOOK_MODE_UNIQUE, false);
    if (ret != 0) { LOGE("shadowhook_init failed: %d", ret); return -1; }

    void *h = shadowhook_hook_sym_name(
        "libc.so", "connect", (void *)my_connect, (void **)&orig_connect);
    if (h == nullptr) { LOGE("hook connect failed: %d", shadowhook_get_errno()); return -2; }

    LOGI("connect hook installed, orig=%p", (void *)orig_connect);
    return 0;
}