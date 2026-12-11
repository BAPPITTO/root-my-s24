# Native components of the DirtyFrag engine.
#
# Why this must be native: DirtyFrag depends on specifying every xfrm SA field itself—
# SPI, algorithm, alg_trunc_len (ICV length)—and attaching a page of **file page cache**
# to a UDP skb. Android's IpSecManager is designed for VPNs and manages the SA and all
# these parameters, so they cannot be specified; splice/vmsplice also have no public Java API.
# These capabilities are available only through netlink (NETLINK_XFRM) and splice(2).
cmake_minimum_required(VERSION 3.22.1)
project(dfr C)

set(CMAKE_C_STANDARD 11)
set(CMAKE_C_FLAGS "${CMAKE_C_FLAGS} -Wall -Wextra -Wno-unused-parameter -fvisibility=hidden")

add_library(dfr SHARED
    dfr_jni.c
    dfr_xfrm.c
    dfr_sha256.c
    aes256.c
    dfr_splice.c
)

find_library(log-lib log)
target_link_libraries(dfr ${log-lib})
