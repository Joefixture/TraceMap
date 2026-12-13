cmake_minimum_required(VERSION 3.18)
project(traceprobe C)
add_library(traceprobe SHARED traceprobe.c)
target_link_options(traceprobe PRIVATE "-Wl,-z,max-page-size=16384")
