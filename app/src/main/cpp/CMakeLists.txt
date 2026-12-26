cmake_minimum_required(VERSION 3.22)
project(onememu LANGUAGES CXX)

add_library(onememu SHARED onememu_native.cpp)

find_library(log-lib log)
find_library(android-lib android)

target_compile_options(onememu PRIVATE -O2 -fvisibility=hidden)
# Support 16 KB page devices (Android 15+): the linker must not assume 4 KB
# load-page alignment or dlopen() fails on those devices.
target_link_options(onememu PRIVATE -Wl,-z,max-page-size=16384)
target_link_libraries(onememu PRIVATE
    ${log-lib}
    ${android-lib}
    dl)
