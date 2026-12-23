# 本地字幕包解压核心：libarchive 3.8.11 + xz 5.8.5(liblzma) + bzip2 1.0.8，
# 源码由 CI 按钉死版本+sha256 校验后解到 third_party/（不进仓库）。
# zip 的 deflate 用 NDK 系统 zlib；rar/rar5/7z 由 libarchive 自带读者，
# 7z 的 LZMA/LZMA2 靠 liblzma，7z/zip 的 BZip2 方法靠 bzip2。
# NDK/CMake 版本单源在 gradle/libs.versions.toml（审计 27）：此处解析引用，
# 不再硬编码。cmake_minimum_required 取单源版本，即只接受钉死的 CMake；
# NDK 实际版本与单源不符直接配置失败，防工具链悄悄漂移。
file(READ "${CMAKE_CURRENT_SOURCE_DIR}/../../../../gradle/libs.versions.toml" _versions_toml)
string(REGEX MATCH "cmake = \"([0-9.]+)\"" _cmake_match "${_versions_toml}")
set(_pinned_cmake "${CMAKE_MATCH_1}")
string(REGEX MATCH "ndk = \"([0-9.]+)\"" _ndk_match "${_versions_toml}")
set(_pinned_ndk "${CMAKE_MATCH_1}")
if(NOT _pinned_cmake OR NOT _pinned_ndk)
    message(FATAL_ERROR "未能从 gradle/libs.versions.toml 解析 ndk/cmake 版本")
endif()
cmake_minimum_required(VERSION ${_pinned_cmake})
project(asarchive C)
if(DEFINED ANDROID_NDK_REVISION AND NOT ANDROID_NDK_REVISION STREQUAL _pinned_ndk)
    message(FATAL_ERROR "NDK 版本 ${ANDROID_NDK_REVISION} 与单源钉版 ${_pinned_ndk} 不符")
endif()
message(STATUS "asarchive toolchain: NDK ${ANDROID_NDK_REVISION} CMake ${CMAKE_VERSION}")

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
# 证据链（v2.0.810 成品 libasarchive.so 实测）：BZ2_* 符号在、lzma_* 符号
# 为零、含 "LZMA codec is unsupported" 字符串，即 liblzma 仍未链入。
# 根源：FindLibLZMA 在 select_library_configurations 之后还会用
# CHECK_LIBRARY_EXISTS(liblzma lzma_auto_decoder ...) 做 try_compile 链接
# 检查；那是独立子工程，"liblzma" 在那里只是普通库名（-lliblzma），不是
# 本工程的 CMake 目标，链接必然失败，三个 LIBLZMA_HAS_* 全为假，
# find_package_handle_standard_args 随即判 LIBLZMA_FOUND 为假，libarchive
# 静默关掉 LZMA（FindBZip2 无此检查，故 bzip2 一直正常）。
# liblzma 由上面钉死版本的 xz 源码自编，三个符号必然存在，直接预置检查
# 结果跳过注定失败的 try_compile；下面的 config.h 硬校验兜底防静默降级。
set(LIBLZMA_INCLUDE_DIR ${THIRD_PARTY}/xz/src/liblzma/api CACHE PATH "" FORCE)
set(LIBLZMA_LIBRARY_RELEASE liblzma CACHE STRING "" FORCE)
set(LIBLZMA_LIBRARY_DEBUG liblzma CACHE STRING "" FORCE)
set(LIBLZMA_HAS_AUTO_DECODER 1 CACHE INTERNAL "")
set(LIBLZMA_HAS_EASY_ENCODER 1 CACHE INTERNAL "")
set(LIBLZMA_HAS_LZMA_PRESET 1 CACHE INTERNAL "")
set(BZIP2_INCLUDE_DIR ${THIRD_PARTY}/bzip2 CACHE PATH "" FORCE)
set(BZIP2_LIBRARY_RELEASE bz2static CACHE STRING "" FORCE)
set(BZIP2_LIBRARY_DEBUG bz2static CACHE STRING "" FORCE)
add_subdirectory(${THIRD_PARTY}/libarchive libarchive-build EXCLUDE_FROM_ALL)

# 配置期硬校验：libarchive 生成的 config.h 必须确认四项能力全开，
# 任一缺失直接配置失败，CI 红，不许再静默降级出包。
file(READ ${CMAKE_CURRENT_BINARY_DIR}/libarchive-build/config.h _asarchive_config_h)
foreach(_cap HAVE_LIBLZMA HAVE_LZMA_H HAVE_LIBBZ2 HAVE_ZLIB_H)
    if(NOT _asarchive_config_h MATCHES "#define ${_cap} 1")
        message(FATAL_ERROR "libarchive 未启用 ${_cap}，7z/zip 解压能力不完整，构建中止")
    endif()
    message(STATUS "asarchive capability check: ${_cap}=1")
endforeach()

add_library(asarchive SHARED archive_jni.c)
target_include_directories(asarchive PRIVATE ${THIRD_PARTY}/libarchive/libarchive)
target_link_libraries(asarchive archive_static)
# 16KB 页对齐（Android 15+ 设备要求）：NDK r28+ 默认 16KB 对齐，
# 显式选项保留作双保险，CI 另断言 LOAD 段对齐（审计 27）
target_link_options(asarchive PRIVATE -Wl,-z,max-page-size=16384)
# CI 符号断言的三个解压入口强制保留：静态库里未被直接引用的对象会被
# 链接器 GC，lzma_raw_decoder 在 CI 838/839 实测被摘掉（836 尚在，
# 同输入翻转）。-u 把它们拉进 .so 并导出，缺失时链接期直接报错，
# 不靠链接器心情。能力是否真开仍由上面的 config.h 硬校验把关，
# 这里只保符号不被 GC，不掩盖能力缺失（未链 liblzma 时 -u 会链接失败）。
target_link_options(asarchive PRIVATE
    -Wl,-u,lzma_raw_decoder
    -Wl,-u,lzma_code
    -Wl,-u,BZ2_bzDecompress)
