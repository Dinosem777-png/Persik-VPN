cmake_minimum_required(VERSION 3.22.1)
project(persik_openvpn3 LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 20)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)

set(OPENVPN3_ROOT "${CMAKE_CURRENT_SOURCE_DIR}/openvpn3")
if(NOT EXISTS "${OPENVPN3_ROOT}/client/ovpncli.cpp")
    message(FATAL_ERROR "Pinned OpenVPN 3 submodule is missing")
endif()

find_package(asio CONFIG REQUIRED)
find_package(lz4 CONFIG REQUIRED)
find_package(fmt CONFIG REQUIRED)
find_package(OpenSSL REQUIRED)

find_program(SWIG_EXECUTABLE swig REQUIRED)
set(SWIG_OUT "${CMAKE_CURRENT_BINARY_DIR}/swig")
file(MAKE_DIRECTORY "${SWIG_OUT}")
add_custom_command(
    OUTPUT "${SWIG_OUT}/ovpncli_wrap.cxx"
    COMMAND "${SWIG_EXECUTABLE}" -c++ -java
        -DOPENVPN_PLATFORM_ANDROID
        -package ru.persikvpn.openvpn3
        -outdir "${SWIG_OUT}"
        -o "${SWIG_OUT}/ovpncli_wrap.cxx"
        -I"${OPENVPN3_ROOT}/client"
        -I"${OPENVPN3_ROOT}"
        "${OPENVPN3_ROOT}/client/ovpncli.i"
    DEPENDS
        "${OPENVPN3_ROOT}/client/ovpncli.i"
        "${OPENVPN3_ROOT}/client/ovpncli.hpp"
    VERBATIM
)

add_library(persik_openvpn3 SHARED
    "${OPENVPN3_ROOT}/client/ovpncli.cpp"
    "${OPENVPN3_ROOT}/openvpn/crypto/data_epoch.cpp"
    "${SWIG_OUT}/ovpncli_wrap.cxx"
)

target_include_directories(persik_openvpn3 PRIVATE
    "${OPENVPN3_ROOT}"
    "${OPENVPN3_ROOT}/client"
)
target_compile_definitions(persik_openvpn3 PRIVATE
    OPENVPN_PLATFORM_ANDROID
    USE_OPENSSL=1
    HAVE_LZ4
    USE_ASIO
    ASIO_STANDALONE
    OPENSSL_API_COMPAT=0x10100000L
)
target_compile_options(persik_openvpn3 PRIVATE
    -include openvpn/log/logbasesimple.hpp
    -Wno-deprecated-declarations
)
target_link_libraries(persik_openvpn3 PRIVATE
    asio::asio
    lz4::lz4
    fmt::fmt
    OpenSSL::SSL
    OpenSSL::Crypto
    log
    android
)
set_target_properties(persik_openvpn3 PROPERTIES
    OUTPUT_NAME "persik_openvpn3"
    CXX_VISIBILITY_PRESET hidden
    VISIBILITY_INLINES_HIDDEN YES
)
