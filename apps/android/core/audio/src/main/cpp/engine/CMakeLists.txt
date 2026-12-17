# Núcleo do motor de som: C++17 puro, sem Android e sem JNI (ADR 014).
add_library(slowcore_engine_core STATIC engine.cpp)
target_include_directories(slowcore_engine_core PUBLIC ${CMAKE_CURRENT_SOURCE_DIR})
set_target_properties(slowcore_engine_core PROPERTIES POSITION_INDEPENDENT_CODE ON CXX_STANDARD 17)
if(MSVC)
    target_compile_options(slowcore_engine_core PRIVATE /W4 /O2 /fp:precise)
else()
    target_compile_options(slowcore_engine_core PRIVATE -Wall -Wextra -O2)
endif()
