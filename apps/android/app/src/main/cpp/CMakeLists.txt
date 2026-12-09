cmake_minimum_required(VERSION 3.22.1)
project(slowcore_dsp CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

# Motor nativo da Camada B (Etapa 5C.3): tom ao vivo + ganho + limiter
add_library(slowcore_dsp SHARED studio_dsp.cpp studio_dsp_jni.cpp)
target_include_directories(slowcore_dsp PRIVATE ${CMAKE_CURRENT_SOURCE_DIR}/third_party)
# -O2 mesmo na versão de teste: o áudio precisa rodar em tempo real no aparelho
target_compile_options(slowcore_dsp PRIVATE -O2 -Wall)
target_link_options(slowcore_dsp PRIVATE "-Wl,-z,max-page-size=16384")
