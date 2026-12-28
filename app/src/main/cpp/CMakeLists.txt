cmake_minimum_required(VERSION 3.22.1)
project("a52sprocam_isp" LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

# Optimization flags tuned for Snapdragon 778G (SM7325: Cortex-A78 + A55, ARMv8.2-A NEON)
if(ANDROID_ABI STREQUAL "arm64-v8a")
    set(ARCH_FLAGS "-O3 -march=armv8.2-a+simd+fp16 -mtune=cortex-a78 -ffast-math -funroll-loops")
elseif(ANDROID_ABI STREQUAL "armeabi-v7a")
    set(ARCH_FLAGS "-O3 -mfpu=neon-vfpv4 -ffast-math -funroll-loops")
else()
    set(ARCH_FLAGS "-O3 -ffast-math")
endif()

set(CMAKE_CXX_FLAGS "${CMAKE_CXX_FLAGS} ${ARCH_FLAGS}")

add_library(a52sprocam_isp SHARED
    engine_core.cpp
    hdr10_merger.cpp
    mfnr_processor.cpp
    color_matcher.cpp
    tone_mapper.cpp
    upscaler.cpp
    video_frame_pipeline.cpp
    native_bridge.cpp
)

find_library(log-lib log)
find_library(jnigraphics-lib jnigraphics)
find_library(android-lib android)
find_library(gles3-lib GLESv3)
find_library(egl-lib EGL)

target_link_libraries(a52sprocam_isp
    ${log-lib}
    ${jnigraphics-lib}
    ${android-lib}
    ${gles3-lib}
    ${egl-lib}
)
