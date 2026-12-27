cmake_minimum_required(VERSION 3.22)
project(persikvpn_openvpn3 LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 20)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)

# Build only the native client core used by the Android app. The Android TUN
# adapter and session lifecycle are deliberately separate follow-up work.
include(FetchContent)

set(ENABLE_PROGRAMS OFF CACHE BOOL "" FORCE)
set(ENABLE_TESTING OFF CACHE BOOL "" FORCE)
set(MBEDTLS_FATAL_WARNINGS OFF CACHE BOOL "" FORCE)
set(LZ4_BUILD_CLI OFF CACHE BOOL "" FORCE)
set(LZ4_BUILD_LEGACY_LZ4C OFF CACHE BOOL "" FORCE)
set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(BUILD_STATIC_LIBS ON CACHE BOOL "" FORCE)

FetchContent_Declare(
    asio
    GIT_REPOSITORY https://github.com/chriskohlhoff/asio.git
    GIT_TAG 12e0ce9e0500bf0f247dbd1ae894272656456079
)
FetchContent_Declare(
    fmt
    GIT_REPOSITORY https://github.com/fmtlib/fmt.git
    GIT_TAG 123913715afeb8a437e6388b4473fcc4753e1c9a
)
FetchContent_Declare(
    lz4
    GIT_REPOSITORY https://github.com/lz4/lz4.git
    GIT_TAG ebb370ca83af193212df4dcbadcc5d87bc0de2f0
    SOURCE_SUBDIR build/cmake
)
FetchContent_Declare(
    mbedtls
    GIT_REPOSITORY https://github.com/Mbed-TLS/mbedtls.git
    GIT_TAG 22098d41c6620ce07cf8a0134d37302355e1e5ef
)

FetchContent_GetProperties(asio)
if(NOT asio_POPULATED)
    FetchContent_Populate(asio)
endif()
FetchContent_MakeAvailable(fmt lz4 mbedtls)

set(OPENVPN3_ROOT "${CMAKE_CURRENT_SOURCE_DIR}/openvpn3")
if(NOT EXISTS "${OPENVPN3_ROOT}/client/ovpncli.cpp")
    message(FATAL_ERROR "Pinned OpenVPN 3 submodule is missing. Initialize recursive submodules.")
endif()

add_library(persik_openvpn3 SHARED
    "${OPENVPN3_ROOT}/client/ovpncli.cpp"
    "${OPENVPN3_ROOT}/openvpn/crypto/data_epoch.cpp"
    jni_bridge.cpp
)

target_include_directories(persik_openvpn3 PRIVATE
    "${OPENVPN3_ROOT}"
    "${OPENVPN3_ROOT}/client"
    "${asio_SOURCE_DIR}/asio/include"
    "${lz4_SOURCE_DIR}/lib"
)

target_compile_definitions(persik_openvpn3 PRIVATE
    OPENVPN_PLATFORM_ANDROID
    ASIO_STANDALONE
    USE_ASIO
    USE_MBEDTLS
    HAVE_LZ4
)

target_link_libraries(persik_openvpn3 PRIVATE
    mbedtls
    mbedx509
    mbedcrypto
    lz4_static
    fmt
    log
    android
)

# Avoid exporting implementation symbols unnecessarily.
set_target_properties(persik_openvpn3 PROPERTIES
    CXX_VISIBILITY_PRESET hidden
    VISIBILITY_INLINES_HIDDEN YES
)
