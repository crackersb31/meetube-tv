cmake_minimum_required(VERSION 3.22.1)
project(shield_ffvp9 C)

set(PREBUILT_DIR "${CMAKE_CURRENT_SOURCE_DIR}/prebuilt/${ANDROID_ABI}")
if(NOT EXISTS "${PREBUILT_DIR}/lib/libavcodec.a" OR NOT EXISTS "${PREBUILT_DIR}/lib/libavutil.a")
    message(FATAL_ERROR "Missing prebuilt ffvp9 static libs in ${PREBUILT_DIR}. Run android/scripts/build_ffvp9.sh first.")
endif()

add_library(avcodec STATIC IMPORTED)
set_target_properties(avcodec PROPERTIES IMPORTED_LOCATION "${PREBUILT_DIR}/lib/libavcodec.a")

add_library(avutil STATIC IMPORTED)
set_target_properties(avutil PROPERTIES IMPORTED_LOCATION "${PREBUILT_DIR}/lib/libavutil.a")

add_library(shield_ffvp9 SHARED ffvp9_jni.c)
target_include_directories(shield_ffvp9 PRIVATE "${PREBUILT_DIR}/include")
target_compile_options(shield_ffvp9 PRIVATE -O3 -Wall -Wextra -Wno-unused-parameter)
target_link_options(shield_ffvp9 PRIVATE -Wl,--exclude-libs,ALL -Wl,-z,max-page-size=16384)
target_link_libraries(shield_ffvp9 avcodec avutil log m)
