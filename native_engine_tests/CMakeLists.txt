cmake_minimum_required(VERSION 3.16)
project(bn_en_keyboard LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)

add_executable(keyboard_app src/main.cpp)
target_include_directories(keyboard_app PRIVATE include)

enable_testing()
add_executable(test_keyboard tests/test_keyboard.cpp)
target_include_directories(test_keyboard PRIVATE include)
add_test(NAME KeyboardTests COMMAND test_keyboard)
