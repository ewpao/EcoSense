cmake_minimum_required(VERSION 3.22.1)
project(ecosense_pocket LANGUAGES C CXX)

if(NOT EXISTS "${LLAMA_SOURCE_DIR}/include/llama.h")
    message(FATAL_ERROR "Missing llama.cpp source. Run tools/prepare-offline-ai.ps1.")
endif()

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)
add_compile_options($<$<CONFIG:Debug>:-O2>)
if(CMAKE_CXX_COMPILER_ID MATCHES "Clang")
    # Native assertion messages retain __FILE__ even when debug symbols are stripped.
    add_compile_options(
        "-ffile-prefix-map=${LLAMA_SOURCE_DIR}=llama.cpp"
        "-ffile-prefix-map=${CMAKE_CURRENT_SOURCE_DIR}=ecosense"
        "-ffile-prefix-map=${CMAKE_BINARY_DIR}=build"
    )
endif()
set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_COMMON OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TOOLS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_SERVER OFF CACHE BOOL "" FORCE)
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
set(GGML_CPU_REPACK OFF CACHE BOOL "" FORCE)
set(GGML_CPU_KLEIDIAI OFF CACHE BOOL "" FORCE)
if(ANDROID_ABI STREQUAL "x86_64")
    set(GGML_AVX OFF CACHE BOOL "" FORCE)
    set(GGML_AVX2 OFF CACHE BOOL "" FORCE)
    set(GGML_F16C OFF CACHE BOOL "" FORCE)
    set(GGML_FMA OFF CACHE BOOL "" FORCE)
endif()

add_subdirectory("${LLAMA_SOURCE_DIR}" llama EXCLUDE_FROM_ALL)
add_library(ecosense_pocket SHARED pocket_jni.cpp)
target_link_libraries(ecosense_pocket PRIVATE llama)
