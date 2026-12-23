cmake_minimum_required(VERSION 3.22.1)
project(smolvlm_jni LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

# Build only the inference libraries needed by the JNI bridge. llama.cpp's tools
# option pulls in several command-line applications that are not used on Android.
set(LLAMA_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_SERVER OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_COMMON OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TOOLS OFF CACHE BOOL "" FORCE)
set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
set(GGML_LLAMAFILE OFF CACHE BOOL "" FORCE)

# Always optimize native ML kernels even in Android debug builds (-O0 makes llama.cpp/mtmd 20-50x slower).
set(CMAKE_C_FLAGS_DEBUG "${CMAKE_C_FLAGS_DEBUG} -O3 -DNDEBUG")
set(CMAKE_CXX_FLAGS_DEBUG "${CMAKE_CXX_FLAGS_DEBUG} -O3 -DNDEBUG")

add_subdirectory(llama.cpp llama_build)

# Build upstream mtmd's library sources directly. Its CMakeLists also declares
# command-line executables; Android Gradle asks Ninja for every executable
# target, even when that subdirectory is marked EXCLUDE_FROM_ALL.
find_package(Threads REQUIRED)
add_library(mtmd STATIC
    llama.cpp/tools/mtmd/mtmd.cpp
    llama.cpp/tools/mtmd/mtmd-audio.cpp
    llama.cpp/tools/mtmd/clip.cpp
    llama.cpp/tools/mtmd/mtmd-helper.cpp
)
target_include_directories(mtmd
    PUBLIC llama.cpp/tools/mtmd
    PRIVATE llama.cpp llama.cpp/vendor
)
target_link_libraries(mtmd PUBLIC ggml llama PRIVATE Threads::Threads)
target_compile_features(mtmd PRIVATE cxx_std_17)
target_compile_options(mtmd PRIVATE -Wno-cast-qual)

add_library(smolvlm_jni SHARED smolvlm_jni.cpp)

target_include_directories(smolvlm_jni PRIVATE
    ${CMAKE_CURRENT_SOURCE_DIR}/llama.cpp/include
    ${CMAKE_CURRENT_SOURCE_DIR}/llama.cpp/ggml/include
    ${CMAKE_CURRENT_SOURCE_DIR}/llama.cpp/tools/mtmd
)

find_library(android_log_library log REQUIRED)
find_library(android_library android REQUIRED)

target_link_libraries(smolvlm_jni
    llama
    mtmd
    ${android_library}
    ${android_log_library}
)
