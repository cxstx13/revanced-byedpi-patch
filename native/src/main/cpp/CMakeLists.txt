cmake_minimum_required(VERSION 3.22.1)
project("byedpi_hook")

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_C_STANDARD 11)

# 1. Загрузка ShadowHook (ByteDance)
include(FetchContent)
FetchContent_Declare(
    shadowhook
    GIT_REPOSITORY https://github.com/bytedance/android-shadow-hook.git
    GIT_TAG        v1.0.9
)
FetchContent_MakeAvailable(shadowhook)

# 2. Загрузка ByeDPI (оригинальный репозиторий hufrea/byedpi как надежный источник)
# Если вы используете форк sonjiwu2, замените GIT_REPOSITORY на нужный URL
FetchContent_Declare(
    byedpi
    GIT_REPOSITORY https://github.com/hufrea/byedpi.git
    GIT_TAG        main
)
# Отключаем установку исполняемого файла byedpi, нам нужна только статическая библиотека
set(BYEDPI_BUILD_EXECUTABLE OFF CACHE BOOL "" FORCE)
FetchContent_MakeAvailable(byedpi)

# 3. Наша нативная библиотека
add_library(${CMAKE_PROJECT_NAME} SHARED
    native-hook.cpp
    byedpi_runner.c
)

target_include_directories(${CMAKE_PROJECT_NAME} PRIVATE
    ${shadowhook_SOURCE_DIR}/include
    ${byedpi_SOURCE_DIR}
)

target_link_libraries(${CMAKE_PROJECT_NAME}
    android
    log
    shadowhook::shadowhook
    byedpi_lib  # Статическая библиотека, собранная из исходников ByeDPI
)