set(GH_HOST "https://")
string(APPEND GH_HOST "https://github.com")

# 1. Скачиваем только C/C++ исходники ShadowHook
FetchContent_Declare(
    shadowhook
    GIT_REPOSITORY "${GH_HOST}bytedance/android-inline-hook.git"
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
    GIT_REPOSITORY "${GH_HOST}hufrea/byedpi.git"
    GIT_TAG        main
    GIT_SHALLOW    TRUE
)
