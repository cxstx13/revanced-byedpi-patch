cmake_minimum_required(VERSION 3.22.1)
project(byedpi_hook C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_C_STANDARD 11)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)

include(FetchContent)

set(GH_BASE "https://github.")
string(APPEND GH_BASE "com/")

# 1. Скачиваем только C/C++ исходники ShadowHook
FetchContent_Declare(
    shadowhook
    GIT_REPOSITORY "${GH_BASE}bytedance/android-inline-hook.git"
    GIT_TAG        v1.0.10
    GIT_SHALLOW    TRUE
)
FetchContent_GetProperties(shadowhook)
if(NOT shadowhook_POPULATED)
    FetchContent_Populate(shadowhook)
endif()

file(GLOB SHADOWHOOK_SRC
    "${shadowhook_SOURCE_DIR}/shadowhook/src/main/cpp/*.c"
    "${shadowhook_SOURCE_DIR}/shadowhook/src/main/cpp/arch/arm64/*.c"
    "${shadowhook_SOURCE_DIR}/shadowhook/src/main/cpp/common/*.c"
    "${shadowhook_SOURCE_DIR}/shadowhook/src/main/cpp/third_party/xdl/*.c"
)

add_library(shadowhook_lib STATIC ${SHADOWHOOK_SRC})
target_include_directories(shadowhook_lib PUBLIC
    "${shadowhook_SOURCE_DIR}/shadowhook/src/main/cpp/include"
    "${shadowhook_SOURCE_DIR}/shadowhook/src/main/cpp"
    "${shadowhook_SOURCE_DIR}/shadowhook/src/main/cpp/common"
    "${shadowhook_SOURCE_DIR}/shadowhook/src/main/cpp/arch/arm64"
    "${shadowhook_SOURCE_DIR}/shadowhook/src/main/cpp/third_party/xdl"
)

# 2. Скачиваем исходники ByeDPI
FetchContent_Declare(
    byedpi
    GIT_REPOSITORY "${GH_BASE}hufrea/byedpi.git"
    GIT_TAG        main
    GIT_SHALLOW    TRUE
)
FetchContent_GetProperties(byedpi)
if(NOT byedpi_POPULATED)
    FetchContent_Populate(byedpi)
endif()

file(GLOB BYEDPI_SRC "${byedpi_SOURCE_DIR}/*.c")

add_library(byedpi_lib STATIC ${BYEDPI_SRC})
target_include_directories(byedpi_lib PUBLIC "${byedpi_SOURCE_DIR}")
target_compile_definitions(byedpi_lib PRIVATE _GNU_SOURCE)

# 3. Собираем финальную библиотеку libbyedpi_hook.so
add_library(${CMAKE_PROJECT_NAME} SHARED
    native-hook.cpp
    byedpi_runner.c
)

target_link_libraries(${CMAKE_PROJECT_NAME}
    android
    log
    dl
    shadowhook_lib
    byedpi_lib
)

target_link_options(${CMAKE_PROJECT_NAME} PRIVATE -Wl,--wrap=exit)
