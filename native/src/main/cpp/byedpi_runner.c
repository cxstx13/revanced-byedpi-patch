#include <pthread.h>
#include <getopt.h>
#include <stdlib.h>
#include <jni.h>
#include <android/log.h>

#define LOG_TAG "ByeDPI_Runner"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO,  LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

/* ByeDPI не предоставляет чистого API — вся логика event-loop внутри main().
   Запускаем его в отдельном потоке как локальный SOCKS5-сервер 127.0.0.1:1080. */
extern int main(int argc, char *argv[]);

static void *byedpi_thread(void *arg) {
    (void)arg;
    optind = 1;   /* сброс getopt: иначе ByeDPI увидит argv процесса YouTube */
    char *argv[] = {
        "byedpi",
        "-i", "127.0.0.1",
        "-p", "1080",
        "--split",    "1",
        "--disorder", "1",
        "--tlsrec",   "1+s",
        NULL
    };
    int argc = 11;
    LOGI("starting ByeDPI SOCKS5 engine on 127.0.0.1:1080");
    main(argc, argv);   /* бесконечный event-loop; return сюда не должен приходить */
    LOGE("ByeDPI main returned unexpectedly");
    return NULL;
}

__attribute__((visibility("default")))
JNIEXPORT void JNICALL
Java_com_revanced_patches_youtube_network_dpi_ByeDpiNative_initByeDPI(JNIEnv *env, jobject thiz) {
    (void)env; (void)thiz;
    pthread_t tid;
    if (pthread_create(&tid, NULL, byedpi_thread, NULL) != 0) {
        LOGE("pthread_create failed");
        return;
    }
    pthread_detach(tid);
}

/* Линкуется с -Wl,--wrap=exit: любой exit() из статически прилинкованного ByeDPI
   превращается в завершение только его потока, а не всего процесса YouTube. */
void __wrap_exit(int status) {
    (void)status;
    LOGE("ByeDPI called exit() — thread terminated instead of process");
    pthread_exit(NULL);
}