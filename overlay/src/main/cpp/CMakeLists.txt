cmake_minimum_required(VERSION 3.22.1)
project(overlay_gl C)

add_library(overlay_gl SHARED native_window_geometry.c)
target_link_libraries(overlay_gl android log)
