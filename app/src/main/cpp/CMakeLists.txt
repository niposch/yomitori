# Yomitori's on-device translation: slimt (GPL-2.0-or-later), which runs Firefox's translation models,
# with SentencePiece and ruy (Apache-2.0), and its JNI glue (slimt_jni.cpp, yomitori_translation);
# with YOMITORI_LFM2 (unless -Pyomitori.lfm2=false), llama.cpp (MIT), which runs LFM2, and its JNI glue
# (llm_jni.cpp, yomitori_llm). The sources are downloaded by app/build.gradle.kts's nativeSources task
# at fixed commits and passed in as SLIMT_SOURCE_DIR and LLAMA_SOURCE_DIR.
cmake_minimum_required(VERSION 3.22.1)

project(yomitori_translation CXX C)

# Optimized also in debug builds: unoptimized, translating takes seconds instead of milliseconds.
set(CMAKE_BUILD_TYPE Release CACHE STRING "" FORCE)
set(CMAKE_CXX_STANDARD 20)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)

set(WITH_TESTS OFF CACHE BOOL "" FORCE)
set(BUILD_SHARED OFF CACHE BOOL "" FORCE)
set(BUILD_STATIC ON CACHE BOOL "" FORCE)
set(BUILD_PYTHON OFF CACHE BOOL "" FORCE)
set(BUILD_JNI OFF CACHE BOOL "" FORCE)
set(USE_BUILTIN_SENTENCEPIECE ON CACHE BOOL "" FORCE)
set(SPM_ENABLE_SHARED OFF CACHE BOOL "" FORCE)
set(SPM_ENABLE_TCMALLOC OFF CACHE BOOL "" FORCE)

# Only what the library uses ends up in it
set(CMAKE_C_FLAGS "${CMAKE_C_FLAGS} -ffunction-sections -fdata-sections -fvisibility=hidden")
set(CMAKE_CXX_FLAGS "${CMAKE_CXX_FLAGS} -ffunction-sections -fdata-sections -fvisibility=hidden -fvisibility-inlines-hidden")

# slimt's sources include "slimt/*.hh" from its root and its generated headers from its build directory
include_directories(${SLIMT_SOURCE_DIR} ${CMAKE_BINARY_DIR}/slimt)
add_subdirectory(${SLIMT_SOURCE_DIR} slimt EXCLUDE_FROM_ALL)

add_library(yomitori_translation SHARED slimt_jni.cpp)
target_include_directories(yomitori_translation PRIVATE ${SLIMT_SOURCE_DIR})
target_link_libraries(yomitori_translation PRIVATE slimt-static log)
target_link_options(yomitori_translation PRIVATE -Wl,--gc-sections)

if(YOMITORI_LFM2)
  # llama.cpp, for the CPU only, built into yomitori_llm. On phones for ARMv8.2 with dot products
  # (2018's Cortex-A55/A75 on), which Lfm2Translation checks for before loading it; on the emulator
  # with AVX and F16C, which its virtual processor has (not AVX2 or FMA).
  set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
  foreach(option LLAMA_BUILD_COMMON LLAMA_BUILD_TESTS LLAMA_BUILD_TOOLS LLAMA_BUILD_EXAMPLES LLAMA_BUILD_SERVER LLAMA_BUILD_APP LLAMA_OPENSSL GGML_NATIVE GGML_OPENMP GGML_CPU_KLEIDIAI)
    set(${option} OFF CACHE BOOL "" FORCE)
  endforeach()
  if(ANDROID_ABI STREQUAL "arm64-v8a")
    set(GGML_CPU_ARM_ARCH "armv8.2-a+dotprod+fp16" CACHE STRING "" FORCE)
  elseif(ANDROID_ABI STREQUAL "x86_64")
    foreach(option GGML_AVX GGML_F16C)
      set(${option} ON CACHE BOOL "" FORCE)
    endforeach()
    foreach(option GGML_AVX2 GGML_FMA GGML_BMI2 GGML_AVX512)
      set(${option} OFF CACHE BOOL "" FORCE)
    endforeach()
  endif()
  add_subdirectory(${LLAMA_SOURCE_DIR} llama EXCLUDE_FROM_ALL)

  add_library(yomitori_llm SHARED llm_jni.cpp)
  target_link_libraries(yomitori_llm PRIVATE llama log)
  target_link_options(yomitori_llm PRIVATE -Wl,--gc-sections)
endif()
