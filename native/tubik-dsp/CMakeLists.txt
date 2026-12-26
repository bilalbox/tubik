cmake_minimum_required(VERSION 3.22.1)
project(tubik_dsp LANGUAGES C CXX)

option(TUBIK_DSP_BUILD_TESTS "Build C/C++ unit and parity tests" OFF)
option(TUBIK_DSP_ENABLE_SANITIZERS "Enable ASan + UBSan on tubik_dsp and tests" OFF)
option(TUBIK_DSP_BUILD_ZERO_ALLOC_TEST "Build non-ASan zero-allocation verification binary" OFF)

set(TUBIK_DSP_ORT_INCLUDE_DIR "" CACHE PATH "Path to ONNX Runtime C headers")
set(TUBIK_DSP_ORT_LIBRARY "" CACHE FILEPATH "Path to ONNX Runtime shared/static library")
set(TUBIK_DSP_ORT_IMPLIB "" CACHE FILEPATH "Windows import library (.lib) for onnxruntime.dll")

if(NOT TARGET onnxruntime::onnxruntime)
    if(TUBIK_DSP_ORT_INCLUDE_DIR AND TUBIK_DSP_ORT_LIBRARY)
        add_library(onnxruntime::onnxruntime SHARED IMPORTED)
        set_target_properties(onnxruntime::onnxruntime PROPERTIES
            IMPORTED_LOCATION "${TUBIK_DSP_ORT_LIBRARY}"
            INTERFACE_INCLUDE_DIRECTORIES "${TUBIK_DSP_ORT_INCLUDE_DIR}"
        )
        if(WIN32 AND TUBIK_DSP_ORT_IMPLIB)
            set_target_properties(onnxruntime::onnxruntime PROPERTIES
                IMPORTED_IMPLIB "${TUBIK_DSP_ORT_IMPLIB}"
            )
        endif()
    else()
        find_package(onnxruntime REQUIRED CONFIG)
    endif()
endif()

add_library(tubik_pffft STATIC
    third_party/pffft/src/pffft.c
    third_party/pffft/src/pffft_eight.c
    third_party/pffft/src/pffft_common.c
)
target_include_directories(tubik_pffft
    PUBLIC
        "${CMAKE_CURRENT_SOURCE_DIR}/third_party/pffft/include/pffft"
    PRIVATE
        "${CMAKE_CURRENT_SOURCE_DIR}/third_party/pffft/src"
)
# Float-only: pffft_common.c still includes the double header.
target_compile_definitions(tubik_pffft PRIVATE PFFFT_COMMON_NO_DOUBLE)
# Eight-lane twin is compiled from pffft_eight.c; pffft.c must advertise the twin.
set_source_files_properties(third_party/pffft/src/pffft.c PROPERTIES
    COMPILE_DEFINITIONS PFFFT_EIGHT_TWIN=1
)
# PFFFT_STATIC_DEFINE: we always build pffft as a static lib. Without it, MSVC sees
# dllimport on the symbols we compile into tubik_pffft and fails with C2491.
target_compile_definitions(tubik_pffft PUBLIC PFFFT_ENABLE_FLOAT PFFFT_STATIC_DEFINE)
set_target_properties(tubik_pffft PROPERTIES
    C_STANDARD 99
    C_STANDARD_REQUIRED ON
    POSITION_INDEPENDENT_CODE ON
)

add_library(tubik_dsp STATIC
    src/audio_resampler.cpp
    src/speech_post_filter.cpp
    src/ort_session.cpp
    src/fastenhancer_model.cpp
    src/silero_vad_gate.cpp
    src/music_removal_engine.cpp
    src/dsp_api.cpp
)
add_library(tubik::dsp ALIAS tubik_dsp)
add_library(tubik-dsp ALIAS tubik_dsp)

target_include_directories(tubik_dsp
    PUBLIC
        "${CMAKE_CURRENT_SOURCE_DIR}/include"
    PRIVATE
        "${CMAKE_CURRENT_SOURCE_DIR}/src"
)

target_link_libraries(tubik_dsp
    PUBLIC
        onnxruntime::onnxruntime
    PRIVATE
        tubik_pffft
)

if(NOT WIN32 AND NOT APPLE AND NOT ANDROID)
    target_link_libraries(tubik_dsp PRIVATE pthread m)
elseif(ANDROID)
    target_link_libraries(tubik_dsp PRIVATE m)
endif()

set_target_properties(tubik_dsp PROPERTIES
    CXX_STANDARD 17
    CXX_STANDARD_REQUIRED ON
    CXX_EXTENSIONS OFF
    POSITION_INDEPENDENT_CODE ON
)

if(MSVC)
    target_compile_options(tubik_dsp PRIVATE
        /W4
        /WX
        # C4324: intentional alignas padding for SIMD work buffers (SpeechPostFilter).
        /wd4324
        /EHs-c-
        /GR-
    )
else()
    target_compile_options(tubik_dsp PRIVATE
        -Wall
        -Wextra
        -Wpedantic
        -Werror
        -fno-exceptions
        -fno-rtti
        -ffunction-sections
        -fdata-sections
    )
endif()

if(TUBIK_DSP_ENABLE_SANITIZERS AND NOT MSVC)
    set(TUBIK_SAN_FLAGS -fsanitize=address,undefined -fno-omit-frame-pointer)
    target_compile_options(tubik_pffft PRIVATE ${TUBIK_SAN_FLAGS})
    target_compile_options(tubik_dsp PRIVATE ${TUBIK_SAN_FLAGS})
    target_link_options(tubik_dsp INTERFACE ${TUBIK_SAN_FLAGS})
endif()

if(TUBIK_DSP_BUILD_TESTS)
    enable_testing()

    add_executable(tubik_dsp_c99_smoke tests/c99_smoke_test.c)
    target_link_libraries(tubik_dsp_c99_smoke PRIVATE tubik_dsp)
    set_target_properties(tubik_dsp_c99_smoke PROPERTIES
        C_STANDARD 99
        C_STANDARD_REQUIRED ON
        C_EXTENSIONS OFF
    )
    target_compile_options(tubik_dsp_c99_smoke PRIVATE -Wall -Wextra -Wpedantic -Werror)
    add_test(NAME c99_smoke COMMAND tubik_dsp_c99_smoke)

    add_executable(tubik_dsp_tests
        tests/test_main.cpp
        tests/test_dsp_components.cpp
        tests/test_parity_and_policy.cpp
        tests/test_frame_contract.cpp
    )
    target_include_directories(tubik_dsp_tests PRIVATE
        "${CMAKE_CURRENT_SOURCE_DIR}/src"
        "${CMAKE_CURRENT_SOURCE_DIR}/tests"
    )
    target_link_libraries(tubik_dsp_tests PRIVATE tubik_dsp)
    set_target_properties(tubik_dsp_tests PROPERTIES
        CXX_STANDARD 17
        CXX_STANDARD_REQUIRED ON
        CXX_EXTENSIONS OFF
    )
    target_compile_options(tubik_dsp_tests PRIVATE -Wall -Wextra -Wpedantic -Werror -fno-exceptions -fno-rtti)
    if(TUBIK_DSP_ENABLE_SANITIZERS AND NOT MSVC)
        target_compile_options(tubik_dsp_tests PRIVATE -fsanitize=address,undefined -fno-omit-frame-pointer)
        target_link_options(tubik_dsp_tests PRIVATE -fsanitize=address,undefined)
    endif()
    add_test(
        NAME tubik_dsp_parity_and_unit
        COMMAND tubik_dsp_tests
            "${CMAKE_CURRENT_SOURCE_DIR}/tests/fixtures"
            "${CMAKE_CURRENT_SOURCE_DIR}/../../app/src/main/assets"
    )
endif()

if(TUBIK_DSP_BUILD_ZERO_ALLOC_TEST)
    add_executable(tubik_dsp_zero_alloc_test tests/test_zero_alloc.cpp)
    target_include_directories(tubik_dsp_zero_alloc_test PRIVATE
        "${CMAKE_CURRENT_SOURCE_DIR}/src"
        "${CMAKE_CURRENT_SOURCE_DIR}/tests"
    )
    target_link_libraries(tubik_dsp_zero_alloc_test PRIVATE tubik_dsp ${CMAKE_DL_LIBS})
    target_compile_definitions(tubik_dsp_zero_alloc_test PRIVATE _GNU_SOURCE)
    set_target_properties(tubik_dsp_zero_alloc_test PROPERTIES
        CXX_STANDARD 17
        CXX_STANDARD_REQUIRED ON
        CXX_EXTENSIONS OFF
    )
    target_compile_options(tubik_dsp_zero_alloc_test PRIVATE -Wall -Wextra -Wpedantic -Werror -fno-exceptions -fno-rtti)
endif()
