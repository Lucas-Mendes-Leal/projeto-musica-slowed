# Testes do núcleo do motor no PC (N4.1b): o mesmo engine.cpp do app, sem Android.
#   cmake -S apps/android/core/audio/src/test/cpp -B <pasta de build>
#   cmake --build <pasta de build> --config Release
#   <pasta de build>/[Release/]engine_tests [pasta com WAV PCM 16 bits]
cmake_minimum_required(VERSION 3.16)
project(slowcore_engine_tests CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

add_subdirectory(../../main/cpp/engine engine)

add_executable(engine_tests engine_tests.cpp)
target_link_libraries(engine_tests PRIVATE slowcore_engine_core)
