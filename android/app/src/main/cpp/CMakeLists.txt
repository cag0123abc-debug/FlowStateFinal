cmake_minimum_required(VERSION 3.22.1)

project(flowstate-ai LANGUAGES C CXX)

set(CMAKE_C_STANDARD 11)
set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

# Build a portable CPU-only arm64 runtime. The verified GGUF model is bundled
# as an uncompressed APK asset, then copied into private app storage at first launch.
set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_COMMON OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TOOLS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_SERVER OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_APP OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_UI OFF CACHE BOOL "" FORCE)
set(LLAMA_OPENSSL OFF CACHE BOOL "" FORCE)
set(LLAMA_SUBPROCESS OFF CACHE BOOL "" FORCE)
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
# OpenMP is essential for usable CPU inference speed: with it disabled ggml
# falls back to its internal thread pool and Gemma prompt evaluation becomes
# ~7x slower, pushing a normal prompt past the 60s timeout on mobile.
set(GGML_OPENMP ON CACHE BOOL "" FORCE)
# Link the OpenMP runtime statically so the APK does not need a separate
# libomp.so (the NDK does not install one at a stable path).
set(CMAKE_SHARED_LINKER_FLAGS "${CMAKE_SHARED_LINKER_FLAGS} -static-openmp")
set(GGML_LLAMAFILE OFF CACHE BOOL "" FORCE)
set(GGML_BACKEND_DL OFF CACHE BOOL "" FORCE)
set(GGML_CPU_KLEIDIAI OFF CACHE BOOL "" FORCE)

get_filename_component(LLAMA_CPP_ROOT "${CMAKE_CURRENT_LIST_DIR}/../../../../llama.cpp" ABSOLUTE)
if(NOT EXISTS "${LLAMA_CPP_ROOT}/CMakeLists.txt")
    message(FATAL_ERROR "llama.cpp submodule is missing at ${LLAMA_CPP_ROOT}")
endif()

add_subdirectory("${LLAMA_CPP_ROOT}" "${CMAKE_CURRENT_BINARY_DIR}/llama.cpp")

add_library(flowstate-ai SHARED flowstate_ai.cpp)
target_include_directories(flowstate-ai PRIVATE "${LLAMA_CPP_ROOT}/include")
target_compile_options(flowstate-ai PRIVATE -O3 -fno-exceptions -fno-rtti -Wno-deprecated-declarations)
target_link_libraries(flowstate-ai PRIVATE llama android log)
