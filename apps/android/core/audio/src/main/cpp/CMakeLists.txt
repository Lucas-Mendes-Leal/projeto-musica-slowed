cmake_minimum_required(VERSION 3.22.1)
project(slowcore_engine CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

# Núcleo do motor (C++ puro, o mesmo que compila no PC para os testes)
add_subdirectory(engine)

# Camada JNI fina: uma chamada por bloco de áudio
add_library(slowcore_engine SHARED jni/engine_jni.cpp)
target_link_libraries(slowcore_engine PRIVATE slowcore_engine_core)
target_compile_options(slowcore_engine PRIVATE -O2 -Wall)
target_link_options(slowcore_engine PRIVATE "-Wl,-z,max-page-size=16384")
