cmake_minimum_required(VERSION 3.22.1)
project(slowcore_bench CXX)
set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
add_library(slowcore_bench SHARED bench_chain.cpp bench_jni.cpp)
# Reaproveita a Signalsmith (MIT) que já está no app atual
target_include_directories(slowcore_bench PRIVATE ${CMAKE_CURRENT_SOURCE_DIR}/../../../../../../apps/android/app/src/main/cpp/third_party)
target_compile_options(slowcore_bench PRIVATE -O2 -Wall)
target_link_options(slowcore_bench PRIVATE "-Wl,-z,max-page-size=16384")
