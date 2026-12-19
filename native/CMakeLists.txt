cmake_minimum_required(VERSION 3.22)
project(pcwhisper LANGUAGES C CXX)

if(NOT WHISPER_SRC)
  message(FATAL_ERROR "pass -DWHISPER_SRC=<whisper.cpp checkout>")
endif()

set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)
set(WHISPER_BUILD_TESTS OFF)
set(WHISPER_BUILD_EXAMPLES OFF)
set(WHISPER_BUILD_SERVER OFF)
set(WHISPER_SDL2 OFF)
set(WHISPER_CURL OFF)
set(GGML_OPENMP OFF)
set(GGML_NATIVE OFF)
set(GGML_LLAMAFILE OFF)
set(GGML_CCACHE OFF)
# provisional: ARM level assumed from the Galaxy S21+ (Cortex-A78 class), settle with the speed measured on the phone
set(GGML_CPU_ARM_ARCH "armv8.2-a+dotprod+fp16" CACHE STRING "")

add_subdirectory(${WHISPER_SRC} whisper)

add_library(pcwhisper SHARED pcwhisper_jni.cpp)
target_link_libraries(pcwhisper PRIVATE whisper log)
target_link_options(pcwhisper PRIVATE -Wl,-z,max-page-size=16384 -Wl,--gc-sections)
