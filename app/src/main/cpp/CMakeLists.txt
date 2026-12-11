# Chromaprint (LGPL-2.1+) for Wavy's Shazam-style recognition. Built as a separate shared library that is
# dynamically linked, so the LGPL terms are met; see cpp/chromaprint/LICENSE.md and About > Licenses.
cmake_minimum_required(VERSION 3.22.1)
project(wavyfp CXX C)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

set(CP ${CMAKE_CURRENT_SOURCE_DIR}/chromaprint)

add_library(chromaprint STATIC
    ${CP}/audio_processor.cpp
    ${CP}/chroma.cpp
    ${CP}/chroma_resampler.cpp
    ${CP}/chroma_filter.cpp
    ${CP}/spectrum.cpp
    ${CP}/fft.cpp
    ${CP}/fingerprinter.cpp
    ${CP}/image_builder.cpp
    ${CP}/simhash.cpp
    ${CP}/silence_remover.cpp
    ${CP}/fingerprint_calculator.cpp
    ${CP}/fingerprint_compressor.cpp
    ${CP}/fingerprint_decompressor.cpp
    ${CP}/fingerprinter_configuration.cpp
    ${CP}/fingerprint_matcher.cpp
    ${CP}/chromaprint.cpp
    ${CP}/fft_lib_kissfft.cpp
    ${CP}/utils/base64.cpp
    ${CP}/avresample/resample2.c
    ${CP}/3rdparty/kissfft/kiss_fft.c
    ${CP}/3rdparty/kissfft/tools/kiss_fftr.c
)
target_include_directories(chromaprint PUBLIC ${CP} ${CP}/3rdparty/kissfft ${CP}/3rdparty/kissfft/tools)
target_compile_definitions(chromaprint PRIVATE HAVE_CONFIG_H=1 USE_KISSFFT=1)
set_target_properties(chromaprint PROPERTIES POSITION_INDEPENDENT_CODE ON)

add_library(wavyfp SHARED chromaprint_jni.cpp)
target_link_libraries(wavyfp chromaprint m log)
