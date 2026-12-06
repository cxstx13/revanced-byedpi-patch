#include <pthread.h>
#include <getopt.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>
#include <sys/socket.h>
#include <netinet/in.h>
#include <arpa/inet.h>
#include <jni.h>
#include <android/log.h>

#define LOG_TAG "ByeDPI_Runner"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO,  LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

extern int main(int argc, char *argv[]);

/* Флаг и ID потока движка, чтобы отличать исходящие сокеты самого ByeDPI от сокетов YouTube */
static pthread_t g_byedpi_tid = 0;
static volatile int g_byedpi_running = 0;
static char *g_custom_args = NULL;

int is_byedpi_thread(void) {
    return g_byedpi_running && pthread_equal(pthread_self(), g_byedpi_tid);
}

static void *byedpi_thread(void *arg) {
    char *args_copy = (char *)arg;
    g_byedpi_tid = pthread_self();
    g_byedpi_running = 1;

    optind = 1;
    /* Сброс внутренних переменных getopt (важно для повторного запуска) */
#ifdef __GLIBC__
    optind = 0;
#endif

    char *argv[128];
    int argc = 0;
    argv[argc++] = "byedpi";
    argv[argc++] = "-i";
    argv[argc++] = "127.0.0.1";
    argv[argc++] = "-p";
    argv[argc++] = "1080";

    if (args_copy != NULL && args_copy[0] != '\0') {
        char *saveptr = NULL;
        char *tok = strtok_r(args_copy, " \t\r\n", &saveptr);
        while (tok != NULL && argc < 126) {
            argv[argc++] = tok;
            tok = strtok_r(NULL, " \t\r\n", &saveptr);
        }
    }
    argv[argc] = NULL;

    LOGI("starting ByeDPI SOCKS5 engine on 127.0.0.1:1080 with %d args", argc);
    main(argc, argv);

    LOGE("ByeDPI main returned unexpectedly");
    g_byedpi_running = 0;
    free(args_copy);
    return NULL;
}

__attribute__((visibility("default")))
JNIEXPORT void JNICALL
Java_com_revanced_patches_youtube_network_dpi_ByeDpiNative_initByeDPIWithArgs(
        JNIEnv *env, jclass clazz, jstring jargs) {
    (void)clazz;
    if (g_byedpi_running) {
        LOGI("ByeDPI is already running");
        return;
    }

    const char *utf = jargs ? (*env)->GetStringUTFChars(env, jargs, NULL) : NULL;
    char *args_copy = utf ? strdup(utf) : strdup("");
    if (utf) {
        (*env)->ReleaseStringUTFChars(env, jargs, utf);
    }

    pthread_t tid;
    if (pthread_create(&tid, NULL, byedpi_thread, args_copy) != 0) {
        LOGE("pthread_create failed");
        free(args_copy);
        return;
    }
    pthread_detach(tid);
}

/* Обратная совместимость со старым вызовом без аргументов */
__attribute__((visibility("default")))
JNIEXPORT void JNICALL
Java_com_revanced_patches_youtube_network_dpi_ByeDpiNative_initByeDPI(JNIEnv *env, jclass clazz) {
    jstring def = (*env)->NewStringUTF(
        env,
        "-d1 -d3+s -s6+s -d9+s -s12+s -d15+s -s20+s -d25+s -s30+s -d35+s -r1+s -S -a1 -As -d1 -d3+s -s6+s -d9+s -s12+s -d15+s -s20+s -d25+s -s30+s -d35+s -S -a1"
    );
    Java_com_revanced_patches_youtube_network_dpi_ByeDpiNative_initByeDPIWithArgs(env, clazz, def);
    (*env)->DeleteLocalRef(env, def);
}

void __wrap_exit(int status) {
    (void)status;
    LOGE("ByeDPI called exit() — thread terminated instead of process");
    g_byedpi_running = 0;
    pthread_exit(NULL);
}
