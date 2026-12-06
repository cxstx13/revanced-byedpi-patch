#include <jni.h>
#include <sys/socket.h>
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

static int send_all(int fd, const void *buf, size_t n) {
    const uint8_t *p = (const uint8_t *)buf;
    while (n) {
        struct pollfd pf = { fd, POLLOUT, 0 };
        if (poll(&pf, 1, 5000) <= 0) return -1;
        ssize_t w = send(fd, p, n, MSG_NOSIGNAL);
        if (w < 0) {
            if (errno == EINTR || errno == EAGAIN || errno == EWOULDBLOCK) continue;
            return -1;
        }
        p += w;
        n -= (size_t)w;
    }
    return 0;
}

static int recv_all(int fd, void *buf, size_t n) {
    uint8_t *p = (uint8_t *)buf;
    while (n) {
        struct pollfd pf = { fd, POLLIN, 0 };
        if (poll(&pf, 1, 5000) <= 0) return -1;
        ssize_t r = recv(fd, p, n, 0);
        if (r < 0) {
            if (errno == EINTR || errno == EAGAIN || errno == EWOULDBLOCK) continue;
            return -1;
        }
        if (r == 0) return -1;
        p += r;
        n -= (size_t)r;
    }
    return 0;
}

static int wait_connect(int fd) {
    struct pollfd pf = { fd, POLLOUT, 0 };
    if (poll(&pf, 1, 3000) <= 0) return -1;
    int err = 0;
    socklen_t len = sizeof(err);
    if (getsockopt(fd, SOL_SOCKET, SO_ERROR, &err, &len) < 0 || err != 0) {
        return -1;
    }
    return 0;
}

static int socks5_handshake(int fd, const struct sockaddr *target) {
    const uint8_t greet[3] = { 0x05, 0x01, 0x00 };
    if (send_all(fd, greet, 3) < 0) return -1;

    uint8_t r1[2];
    if (recv_all(fd, r1, 2) < 0) return -1;
    if (r1[0] != 0x05 || r1[1] != 0x00) return -1;

    uint8_t req[22];
    size_t reqlen;
    req[0] = 0x05; req[1] = 0x01; req[2] = 0x00;

    if (target->sa_family == AF_INET) {
        const struct sockaddr_in *sa = (const struct sockaddr_in *)target;
        req[3] = 0x01;
        memcpy(req + 4, &sa->sin_addr.s_addr, 4);
        memcpy(req + 8, &sa->sin_port, 2);
        reqlen = 10;
    } else if (target->sa_family == AF_INET6) {
        const struct sockaddr_in6 *sa = (const struct sockaddr_in6 *)target;
        req[3] = 0x04;
        memcpy(req + 4, sa->sin6_addr.s6_addr, 16);
        memcpy(req + 20, &sa->sin6_port, 2);
        reqlen = 22;
    } else {
        return -1;
    }

    if (send_all(fd, req, reqlen) < 0) return -1;

    uint8_t r2[10];
    if (recv_all(fd, r2, 10) < 0) return -1;
    if (r2[0] != 0x05 || r2[1] != 0x00) return -1;

    return 0;
}

static inline uint16_t port_of(const struct sockaddr *a) {
    return (a->sa_family == AF_INET)
        ? ntohs(((const struct sockaddr_in *)a)->sin_port)
        : ntohs(((const struct sockaddr_in6 *)a)->sin6_port);
}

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
            int saved_errno = errno;

            if (rc == 0 || (rc < 0 && saved_errno == EINPROGRESS)) {
                if (rc < 0 && wait_connect(fd) < 0) {
                    LOGE("Proxy socket connect timeout, fallback");
                    return orig_connect(fd, addr, addrlen);
                }
                if (socks5_handshake(fd, addr) == 0) {
                    LOGI("Redirected port %u via local ByeDPI SOCKS5", port);
                    errno = 0;
                    return 0;
                }
            }
            LOGE("SOCKS5 handshake failed, fallback to direct");
            return orig_connect(fd, addr, addrlen);
        }
    }
    return orig_connect(fd, addr, addrlen);
}

extern "C" JNIEXPORT jint JNICALL
Java_com_revanced_patches_youtube_network_dpi_ByeDpiNative_initHooks(JNIEnv *, jobject) {
    int ret = shadowhook_init(SHADOWHOOK_MODE_UNIQUE, false);
    if (ret != 0) {
        LOGE("shadowhook_init failed: %d", ret);
        return -1;
    }

    void *h = shadowhook_hook_sym_name(
        "libc.so", "connect", (void *)my_connect, (void **)&orig_connect);
    if (h == nullptr) {
        LOGE("hook connect failed: %d", shadowhook_get_errno());
        return -2;
    }

    LOGI("connect hook installed successfully");
    return 0;
}
