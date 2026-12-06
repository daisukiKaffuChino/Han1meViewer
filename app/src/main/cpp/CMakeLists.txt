cmake_minimum_required(VERSION 3.22.1)
project("Han1meViewer")

add_library(
        chino
        SHARED
        chino.cpp
        kaffu.c
)

set_target_properties(
        chino
        PROPERTIES
        C_VISIBILITY_PRESET hidden
        CXX_VISIBILITY_PRESET hidden
        VISIBILITY_INLINES_HIDDEN ON
)
