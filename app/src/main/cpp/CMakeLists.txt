cmake_minimum_required(VERSION 3.22)
project(readwing_audio C CXX)
set(CMAKE_CXX_STANDARD 17)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)
set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
set(GGML_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(GGML_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(GGML_CPU_ALL_VARIANTS OFF CACHE BOOL "" FORCE)
set(GGML_LLAMAFILE OFF CACHE BOOL "" FORCE)
# Android cppFlags do not reach the C quantization/matmul kernels. Optimize both languages,
# without fast-math, reduced precision, or changes to the generated/decoded frames.
add_compile_options(-O3)
set(Z ${CMAKE_CURRENT_SOURCE_DIR}/../../../../third_party/zonos3)
add_subdirectory(../../../../third_party/ggml ggml)
function(embed_json file symbol header)
 file(READ ${Z}/registries/${file} hex HEX)
 string(LENGTH "${hex}" len)
 math(EXPR ZONOS3_EMBED_LEN "${len}/2")
 string(REGEX REPLACE "([0-9a-f][0-9a-f])" "0x\\1," ZONOS3_EMBED_BYTES "${hex}")
 set(ZONOS3_EMBED_SOURCE "${file}")
 set(ZONOS3_EMBED_SYMBOL ${symbol})
 configure_file(${Z}/src/embed-json.h.in ${CMAKE_CURRENT_BINARY_DIR}/${header} @ONLY)
endfunction()
embed_json(languages.json zonos3_languages_json zonos3-languages-json.h)
embed_json(generation.json zonos3_generation_json zonos3-generation-json.h)
embed_json(short_text.json zonos3_short_text_json zonos3-short-text-json.h)
add_library(readwing-audio SHARED audiobook.cpp
 ${Z}/src/zonos3.cpp ${Z}/src/zonos3-graph.cpp ${Z}/src/zonos3-sampler.cpp
 ${Z}/src/zonos3-prompt.cpp ${Z}/src/zonos3-tokenizer.cpp ${Z}/src/zonos3-steer.cpp
 ${Z}/src/zonos3-languages.cpp ${Z}/src/zonos3-generation.cpp ${Z}/src/zonos3-text.cpp
 ${Z}/src/zonos3-phonemes.cpp ${Z}/src/zonos3-laci.cpp ${Z}/src/zonos3-span-follow.cpp
 ${Z}/src/zonos3-short-text.cpp ${Z}/src/zonos3-accent.cpp ${Z}/src/zonos3-edit.cpp
 ${Z}/src/zac.cpp ${Z}/vendor/lmdb/mdb.c ${Z}/vendor/lmdb/midl.c)
target_include_directories(readwing-audio PRIVATE ${Z}/src ${Z}/vendor ${Z}/vendor/lmdb ${CMAKE_CURRENT_BINARY_DIR})
target_link_libraries(readwing-audio PRIVATE ggml android log)
target_link_options(readwing-audio PRIVATE "-Wl,-z,max-page-size=16384")
add_library(readwing_model_files SHARED model_files.cpp)
target_link_libraries(readwing_model_files PRIVATE dl)
target_link_options(readwing_model_files PRIVATE "-Wl,-z,max-page-size=16384")
