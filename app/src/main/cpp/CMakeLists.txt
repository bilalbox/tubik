cmake_minimum_required(VERSION 3.22.1)
project(tubik_native LANGUAGES C CXX)

option(TUBIK_DSP_HOST_JNI_ONLY "Build only tubik_dsp_jni for host JVM tests" OFF)
set(TUBIK_DSP_ORT_JNI_DIR "" CACHE PATH "Path to extracted ONNX Runtime jni/<abi> directory")

if(NOT TUBIK_DSP_HOST_JNI_ONLY)
    add_library(
        tubik_native
        SHARED
        tubik_native.cpp
    )

    target_compile_options(
        tubik_native
        PRIVATE
        -std=c++17
        -fvisibility=hidden
        -fno-rtti
        -fno-exceptions
        # NDK r28 clang 19 miscompiles the slot-decode loop when vectorized (arm64, x86, x86_64),
        # which corrupts the decoded player path and silently disables stream fallback. The library is
        # tiny and not performance sensitive, so keep vectorization off.
        -fno-vectorize
        -fno-slp-vectorize
        -ffunction-sections
        -fdata-sections
        -ffile-prefix-map=${CMAKE_CURRENT_SOURCE_DIR}=.
    )

    target_link_options(
        tubik_native
        PRIVATE
        -Wl,--gc-sections
        -Wl,-z,max-page-size=16384
    )
endif()

if(NOT TUBIK_DSP_ORT_LIBRARY AND TUBIK_DSP_ORT_JNI_DIR AND ANDROID_ABI)
    set(TUBIK_DSP_ORT_LIBRARY "${TUBIK_DSP_ORT_JNI_DIR}/${ANDROID_ABI}/libonnxruntime.so" CACHE FILEPATH "" FORCE)
endif()

set(TUBIK_DSP_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(TUBIK_DSP_BUILD_ZERO_ALLOC_TEST OFF CACHE BOOL "" FORCE)
add_subdirectory("${CMAKE_CURRENT_SOURCE_DIR}/../../../../native/tubik-dsp" tubik_dsp_build)

add_library(
    tubik_dsp_jni
    SHARED
    tubik_dsp_jni.cpp
)

target_link_libraries(
    tubik_dsp_jni
    PRIVATE
    tubik::dsp
)

if(MSVC)
    target_compile_options(
        tubik_dsp_jni
        PRIVATE
        /std:c++17
        /W4
        /WX
        /EHs-c-
        /GR-
    )
else()
    target_compile_options(
        tubik_dsp_jni
        PRIVATE
        -std=c++17
        -fvisibility=hidden
        -fno-rtti
        -fno-exceptions
        -ffunction-sections
        -fdata-sections
        -Wall
        -Wextra
        -Werror
        -ffile-prefix-map=${CMAKE_CURRENT_SOURCE_DIR}=.
    )
endif()

if(TUBIK_DSP_HOST_JNI_ONLY)
    find_package(JNI REQUIRED)
    target_include_directories(tubik_dsp_jni PRIVATE ${JNI_INCLUDE_DIRS})
    if(TUBIK_DSP_ORT_LIBRARY AND NOT WIN32)
        get_filename_component(_ort_lib_dir "${TUBIK_DSP_ORT_LIBRARY}" DIRECTORY)
        set_target_properties(tubik_dsp_jni PROPERTIES BUILD_RPATH "${_ort_lib_dir}")
    endif()
endif()

if(ANDROID)
    target_link_options(
        tubik_dsp_jni
        PRIVATE
        -Wl,--gc-sections
        -Wl,-z,max-page-size=16384
    )
elseif(UNIX AND NOT APPLE)
    target_link_options(
        tubik_dsp_jni
        PRIVATE
        -Wl,--gc-sections
    )
endif()
