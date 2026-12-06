#include <pthread.h>
#include <string.h>
#include <android/log.h>

#define LOG_TAG "ByeDPI_Runner"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

// Объявление основной функции ByeDPI (имя может незначительно отличаться в зависимости от версии,
// в актуальной версии byedpi это обычно `main` или `byedpi_main`. Мы используем стандартный main)
extern int main(int argc, char *argv[]);

static void *byedpi_thread_func(void *arg) {
    LOGI("Starting ByeDPI engine in background thread...");
    
    // Аргументы для запуска: порт 1080, split 1, disorder 1, tlsrec 1+s
    char *argv[] = {
        "byedpi",
        "-p", "1080",
        "--split", "1",
        "--disorder", "1",
        "--tlsrec", "1+s",
        NULL
    };
    int argc = sizeof(argv) / sizeof(argv[0]) - 1;

    int result = main(argc, argv);
    
    if (result != 0) {
        LOGE("ByeDPI engine exited with error code: %d", result);
    } else {
        LOGI("ByeDPI engine stopped gracefully.");
    }
    return NULL;
}

// JNI-функция для запуска из Kotlin
__attribute__((visibility("default")))
JNIEXPORT void JNICALL
Java_com_revanced_patches_youtube_network_dpi_ByeDpiNative_initByeDPI(JNIEnv *env, jobject thiz) {
    pthread_t thread_id;
    int ret = pthread_create(&thread_id, NULL, byedpi_thread_func, NULL);
    if (ret != 0) {
        LOGE("Failed to create ByeDPI thread: %d", ret);
    } else {
        LOGI("ByeDPI thread created successfully.");
        pthread_detach(thread_id); // Отделяем поток, чтобы он не блокировал ресурсы при завершении
    }
}