# 本地字幕包解压核心：libarchive 3.8.11 + xz 5.8.5(liblzma) + bzip2 1.0.8，
# 源码由 CI 按钉死版本+sha256 校验后解到 third_party/（不进仓库）。
# zip 的 deflate 用 NDK 系统 zlib；rar/rar5/7z 由 libarchive 自带读者，
# 7z 的 LZMA/LZMA2 靠 liblzma，7z/zip 的 BZip2 方法靠 bzip2。
cmake_minimum_required(VERSION 3.22.1)
project(asarchive C)

set(THIRD_PARTY ${CMAKE_CURRENT_SOURCE_DIR}/third_party)

# --- bzip2（无 CMake，源文件直编） ---
add_library(bz2static STATIC
    ${THIRD_PARTY}/bzip2/blocksort.c
    ${THIRD_PARTY}/bzip2/huffman.c
    ${THIRD_PARTY}/bzip2/crctable.c
    ${THIRD_PARTY}/bzip2/randtable.c
    ${THIRD_PARTY}/bzip2/compress.c
    ${THIRD_PARTY}/bzip2/decompress.c
    ${THIRD_PARTY}/bzip2/bzlib.c)
target_include_directories(bz2static PUBLIC ${THIRD_PARTY}/bzip2)

# --- xz / liblzma（只编库，不编工具与线程） ---
set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(XZ_TOOL_XZ OFF CACHE BOOL "" FORCE)
set(XZ_TOOL_XZDEC OFF CACHE BOOL "" FORCE)
set(XZ_TOOL_LZMADEC OFF CACHE BOOL "" FORCE)
set(XZ_TOOL_LZMAINFO OFF CACHE BOOL "" FORCE)
set(XZ_DOC OFF CACHE BOOL "" FORCE)
set(XZ_THREADS no CACHE STRING "" FORCE)
add_subdirectory(${THIRD_PARTY}/xz xz-build EXCLUDE_FROM_ALL)

# --- libarchive（只留读者：关工具/测试/写格式依赖/iconv） ---
set(ENABLE_TAR OFF CACHE BOOL "" FORCE)
set(ENABLE_CPIO OFF CACHE BOOL "" FORCE)
set(ENABLE_CAT OFF CACHE BOOL "" FORCE)
set(ENABLE_UNZIP OFF CACHE BOOL "" FORCE)
set(ENABLE_TEST OFF CACHE BOOL "" FORCE)
set(ENABLE_INSTALL OFF CACHE BOOL "" FORCE)
set(ENABLE_XATTR OFF CACHE BOOL "" FORCE)
set(ENABLE_ACL OFF CACHE BOOL "" FORCE)
set(ENABLE_ICONV OFF CACHE BOOL "" FORCE)
set(ENABLE_OPENSSL OFF CACHE BOOL "" FORCE)
set(ENABLE_MBEDTLS OFF CACHE BOOL "" FORCE)
set(ENABLE_NETTLE OFF CACHE BOOL "" FORCE)
set(ENABLE_LIBXML2 OFF CACHE BOOL "" FORCE)
set(ENABLE_EXPAT OFF CACHE BOOL "" FORCE)
set(ENABLE_LZ4 OFF CACHE BOOL "" FORCE)
set(ENABLE_ZSTD OFF CACHE BOOL "" FORCE)
set(ENABLE_LZO OFF CACHE BOOL "" FORCE)
set(ENABLE_LIBB2 OFF CACHE BOOL "" FORCE)
set(ENABLE_PCREPOSIX OFF CACHE BOOL "" FORCE)
set(ENABLE_PCRE2POSIX OFF CACHE BOOL "" FORCE)
set(ENABLE_ZLIB ON CACHE BOOL "" FORCE)
set(ENABLE_LZMA ON CACHE BOOL "" FORCE)
set(ENABLE_BZip2 ON CACHE BOOL "" FORCE)
# 让 libarchive 的 find 模块用上面编好的静态库，而不是去系统里找。
# 注意 CMake 的 FindLibLZMA 认 LIBLZMA_LIBRARY_RELEASE/DEBUG（与 FindBZip2
# 同形），只设 LIBLZMA_LIBRARY 会被 select_library_configurations 覆盖成
# NOTFOUND，liblzma 静默缺席、7z 的 LZMA 解压没编进去（v2.0.807/808 的
# 1934 包里 5 个 7z 全部读取失败即此因）。
set(LIBLZMA_INCLUDE_DIR ${THIRD_PARTY}/xz/src/liblzma/api CACHE PATH "" FORCE)
set(LIBLZMA_LIBRARY_RELEASE liblzma CACHE STRING "" FORCE)
set(LIBLZMA_LIBRARY_DEBUG liblzma CACHE STRING "" FORCE)
set(BZIP2_INCLUDE_DIR ${THIRD_PARTY}/bzip2 CACHE PATH "" FORCE)
set(BZIP2_LIBRARY_RELEASE bz2static CACHE STRING "" FORCE)
set(BZIP2_LIBRARY_DEBUG bz2static CACHE STRING "" FORCE)
add_subdirectory(${THIRD_PARTY}/libarchive libarchive-build EXCLUDE_FROM_ALL)
# liblzma 没找到时 libarchive 只会静默关掉 LZMA，7z 包到真机才读失败；
# 在配置期就地报错，不让这种包再发出去。
if(NOT LIBLZMA_LIBRARY OR LIBLZMA_LIBRARY MATCHES "NOTFOUND")
    message(FATAL_ERROR "liblzma 未被 libarchive 找到，7z/LZMA 支持会缺失")
endif()

add_library(asarchive SHARED archive_jni.c)
target_include_directories(asarchive PRIVATE ${THIRD_PARTY}/libarchive/libarchive)
target_link_libraries(asarchive archive_static)
# 16KB 页对齐（Android 15+ 设备要求）
target_link_options(asarchive PRIVATE -Wl,-z,max-page-size=16384)
