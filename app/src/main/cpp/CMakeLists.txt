cmake_minimum_required(VERSION 3.22.1)
project(fluxboard_native LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

add_library(fluxboard_native SHARED native-lib.cpp)
target_include_directories(fluxboard_native PRIVATE include)

find_library(log-lib log)
target_link_libraries(fluxboard_native ${log-lib})
