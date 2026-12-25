cmake_minimum_required(VERSION 3.22)
project(onememu LANGUAGES CXX)

add_library(onememu SHARED onememu_native.cpp)

find_library(log-lib log)
find_library(android-lib android)

target_compile_options(onememu PRIVATE -O2 -fvisibility=hidden)
target_link_libraries(onememu PRIVATE
    ${log-lib}
    ${android-lib}
    dl)
