# Núcleo do motor de som: C++17 puro, sem Android e sem JNI (ADR 014).
add_library(slowcore_engine_core STATIC engine.cpp varispeed.cpp filters.cpp saturation.cpp reverb_ir.cpp reverb.cpp pan8d.cpp tape.cpp rain.cpp limiter.cpp peakguard.cpp crossfade.cpp)
target_include_directories(slowcore_engine_core PUBLIC ${CMAKE_CURRENT_SOURCE_DIR})
# FFT da Signalsmith (MIT), a mesma cópia que o Modo Estúdio usa (core/effects)
target_include_directories(slowcore_engine_core PRIVATE ${CMAKE_CURRENT_SOURCE_DIR}/../../../../../effects/src/main/cpp/third_party)
set_target_properties(slowcore_engine_core PROPERTIES POSITION_INDEPENDENT_CODE ON CXX_STANDARD 17)
if(MSVC)
    target_compile_options(slowcore_engine_core PRIVATE /W4 /O2 /fp:precise)
else()
    # sem fundir multiplicação e soma (FMA): a conta tem que dar igual à do Chromium, bit a bit
    target_compile_options(slowcore_engine_core PRIVATE -Wall -Wextra -O2 -ffp-contract=off)
endif()
