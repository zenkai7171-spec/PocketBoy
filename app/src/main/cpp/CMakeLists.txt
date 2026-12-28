cmake_minimum_required(VERSION 3.22.1)
project(mgba_android C CXX)

set(CMAKE_C_STANDARD 11)
set(CMAKE_CXX_STANDARD 17)

get_filename_component(MGBA_ROOT "${CMAKE_CURRENT_SOURCE_DIR}/../../../../third_party/mgba" ABSOLUTE)

# Build libmgba as a dependency-free static library with GBA + GB/GBC cores.
set(LIBMGBA_ONLY ON CACHE BOOL "" FORCE)
set(M_CORE_GBA ON CACHE BOOL "" FORCE)
set(M_CORE_GB ON CACHE BOOL "" FORCE)
set(BUILD_STATIC ON CACHE BOOL "" FORCE)
set(BUILD_SHARED OFF CACHE BOOL "" FORCE)
set(DISABLE_DEPS ON CACHE BOOL "" FORCE)
set(DISABLE_FRONTENDS ON CACHE BOOL "" FORCE)
set(USE_DEBUGGERS OFF CACHE BOOL "" FORCE)
set(USE_GDB_STUB OFF CACHE BOOL "" FORCE)
set(USE_EDITLINE OFF CACHE BOOL "" FORCE)
set(USE_ZLIB OFF CACHE BOOL "" FORCE)
set(USE_MINIZIP OFF CACHE BOOL "" FORCE)
set(USE_PNG OFF CACHE BOOL "" FORCE)
set(USE_LIBZIP OFF CACHE BOOL "" FORCE)
set(USE_FFMPEG OFF CACHE BOOL "" FORCE)
set(USE_SQLITE3 OFF CACHE BOOL "" FORCE)
set(USE_ELF OFF CACHE BOOL "" FORCE)
set(USE_LUA OFF CACHE BOOL "" FORCE)
set(USE_LZMA OFF CACHE BOOL "" FORCE)
set(USE_DISCORD_RPC OFF CACHE BOOL "" FORCE)
set(ENABLE_SCRIPTING OFF CACHE BOOL "" FORCE)
set(BUILD_GL OFF CACHE BOOL "" FORCE)
set(BUILD_GLES2 OFF CACHE BOOL "" FORCE)
set(BUILD_GLES3 OFF CACHE BOOL "" FORCE)
set(BUILD_LTO OFF CACHE BOOL "" FORCE)

# Keep emulation at full speed on ARM64 devices; enable ThinLTO for Debug and Release builds.
if(CMAKE_BUILD_TYPE STREQUAL "Debug")
    set(CMAKE_C_FLAGS_DEBUG "${CMAKE_C_FLAGS_DEBUG} -O3 -flto=thin")
    set(CMAKE_CXX_FLAGS_DEBUG "${CMAKE_CXX_FLAGS_DEBUG} -O3 -flto=thin")
    set(CMAKE_SHARED_LINKER_FLAGS_DEBUG "${CMAKE_SHARED_LINKER_FLAGS_DEBUG} -flto=thin")
elseif(CMAKE_BUILD_TYPE STREQUAL "Release")
    set(CMAKE_C_FLAGS_RELEASE "${CMAKE_C_FLAGS_RELEASE} -O3 -flto=thin")
    set(CMAKE_CXX_FLAGS_RELEASE "${CMAKE_CXX_FLAGS_RELEASE} -O3 -flto=thin")
    set(CMAKE_SHARED_LINKER_FLAGS_RELEASE "${CMAKE_SHARED_LINKER_FLAGS_RELEASE} -flto=thin")
else()
    set(CMAKE_C_FLAGS "${CMAKE_C_FLAGS} -O3")
endif()

add_subdirectory("${MGBA_ROOT}" "${CMAKE_CURRENT_BINARY_DIR}/mgba" EXCLUDE_FROM_ALL)

# Fetch Google Oboe for low-latency AAudio output (inherits -O3 and -flto=thin).
include(FetchContent)
FetchContent_Declare(
    oboe
    GIT_REPOSITORY https://github.com/google/oboe.git
    GIT_TAG 1.11.2
    GIT_SHALLOW TRUE
)
FetchContent_MakeAvailable(oboe)

# Match libmgba's internal ABI defines when accessing struct mCore / GB / GBA internals.
get_target_property(MGBA_COMPILE_DEFS mgba COMPILE_DEFINITIONS)

add_library(mgba_android SHARED
    mgba_bridge.c
    mgba_jni.cpp
    oboe_audio.cpp
)

target_include_directories(mgba_android PRIVATE
    "${CMAKE_CURRENT_SOURCE_DIR}"
    "${MGBA_ROOT}/include"
    "${MGBA_ROOT}/src"
    "${CMAKE_CURRENT_BINARY_DIR}/mgba/include"
    "${oboe_SOURCE_DIR}/include"
)

if(MGBA_COMPILE_DEFS)
    target_compile_definitions(mgba_android PRIVATE ${MGBA_COMPILE_DEFS})
endif()
target_compile_definitions(mgba_android PRIVATE
    _GNU_SOURCE
    M_CORE_GBA
    M_CORE_GB
    BUILD_STATIC
)

target_link_options(mgba_android PRIVATE "-Wl,-z,max-page-size=16384")

target_link_libraries(mgba_android PRIVATE
    mgba
    oboe
    android
    log
    GLESv2
    EGL
)
