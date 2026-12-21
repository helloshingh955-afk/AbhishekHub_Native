cmake_minimum_required(VERSION 3.22.1)
project("native_hub")

add_library(native_hub SHARED native_hub.cpp)

find_library(log-lib log)
target_link_libraries(native_hub ${log-lib})
