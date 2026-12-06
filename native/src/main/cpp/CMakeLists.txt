cmake_minimum_required(VERSION 3.22.1)
project(byedpi_hook C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_C_STANDARD 11)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)

include(FetchContent)

# --- ShadowHook (ByteDance inline-hook) ---
FetchContent_Declare(
    shadowhook
    GIT_REPOSITORY https://github.com/bytedance/android-inline-hook.git
    GIT_TAG        v1.0.9
    GIT_SHALLOW    TRUE
)
FetchContent_MakeAvailable(shadowhook)

# --- ByeDPI: нет CMakeLists, собираем его .c вручную как static-библиотеку ---
FetchContent_Declare(
    byedpi
    GIT_REPOSITORY https://github.com/hufrea/byedpi.git
    GIT_TAG        main
    GIT_SHALLOW    TRUE
)
FetchContent_Populate(byedpi)
file(GLOB BYEDPI_SRC "${byedpi_SOURCE_DIR}/*.c")

add_library(byedpi_lib STATIC ${BYEDPI_SRC})
target_include_directories(byedpi_lib PUBLIC ${byedpi_SOURCE_DIR})
# ByeDPI зовёт exit() при фатальных ошибках — не даём ему убить процесс YouTube
target_compile_definitions(byedpi_lib PRIVATE _GNU_SOURCE)

# --- Наша JNI-библиотека ---
add_library(${CMAKE_PROJECT_NAME} SHARED
    native-hook.cpp
    byedpi_runner.c
)

target_include_directories(${CMAKE_PROJECT_NAME} PRIVATE
    ${shadowhook_SOURCE_DIR}/include
    ${shadowhook_SOURCE_DIR}/src/main/cpp/include
    ${byedpi_SOURCE_DIR}
)

target_link_libraries(${CMAKE_PROJECT_NAME}
    android
    log
    dl
    shadowhook
    byedpi_lib
)

# Перехват exit() из статически прилинкованного ByeDPI
target_link_options(${CMAKE_PROJECT_NAME} PRIVATE -Wl,--wrap=exit)