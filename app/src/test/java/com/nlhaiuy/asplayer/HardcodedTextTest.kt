package com.nlhaiuy.asplayer

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 防回退：主源码里含中文的字符串字面量只允许保留清单内的非文案
 * （正则/匹配关键词/日志/内部哨兵/旧缓存兼容值），用户可见文案一律进 strings.xml。
 * 新增硬编码文案会让对应文件计数超限而失败；确属非文案时更新清单并注明理由。
 */
class HardcodedTextTest {

    // 文件 -> 允许保留的含中文字符串字面量个数（理由见各文件处注释）
    private val retained = mapOf(
        "core/Asmr18.kt" to 2, // 日期正则、空结果匹配文本
        "core/BoundedCache.kt" to 1, // 内部 require 消息
        "core/Emoe.kt" to 2, // 来源根目录名匹配
        "core/FileTree.kt" to 13, // 音效/特典/格式/视频后缀匹配正则与关键词、合成路径标记
        "core/Online.kt" to 5, // 字幕目录关键词、视频组合成路径标记
        "core/Subpack.kt" to 1, // 曲目号正则
        "data/Http.kt" to 1, // 日志
        "data/OnlineCache.kt" to 4, // 日志
        "data/SiteBrowse.kt" to 2, // 迁移日志
        "data/Store.kt" to 2, // 日志
        "data/WorkInfoRepository.kt" to 2, // 迁移日志
        "ui/Components.kt" to 2, // 下拉日志
        "ui/CrashLogs.kt" to 1, // 分享裁剪默认省略标记（调用方传资源文案）
        "ui/TrackGroups.kt" to 2, // 目录标题默认回退名（调用方传资源文案）
        "ui/Library.kt" to 1, // 下拉日志
        "ui/Navigation.kt" to 4, // 导航日志
        "ui/Overscroll.kt" to 4, // 橡皮筋日志
        "ui/WorkDetail.kt" to 2, // 年龄分级匹配关键词、下载量默认格式（调用方传资源文案）
        "ui/WorkScreen.kt" to 1, // 旧缓存年龄值兼容匹配
    )

    @Test
    fun noNewHardcodedChineseLiterals() {
        val root = File("src/main/java/com/nlhaiuy/asplayer")
        val actual = mutableMapOf<String, Int>()
        root.walkTopDown().filter { it.extension == "kt" }.forEach { file ->
            val count = cjkLiterals(file.readText())
            if (count > 0) actual[file.relativeTo(root).path.replace(File.separatorChar, '/')] = count
        }
        assertEquals(retained, actual)
    }

    /** 数含 CJK 的字符串字面量（跳过注释，处理转义、模板与原始字符串）。 */
    private fun cjkLiterals(src: String): Int {
        var count = 0
        var i = 0
        val n = src.length
        while (i < n) {
            val c = src[i]
            when {
                c == '/' && i + 1 < n && src[i + 1] == '/' -> {
                    while (i < n && src[i] != '\n') i++
                }
                c == '/' && i + 1 < n && src[i + 1] == '*' -> {
                    var depth = 1
                    i += 2
                    while (i < n && depth > 0) {
                        if (src.startsWith("/*", i)) { depth++; i += 2 }
                        else if (src.startsWith("*/", i)) { depth--; i += 2 }
                        else i++
                    }
                }
                c == '"' && src.startsWith("\"\"\"", i) -> {
                    val end = src.indexOf("\"\"\"", i + 3)
                    val body = if (end < 0) src.substring(i + 3) else src.substring(i + 3, end)
                    if (body.any { it in '一'..'鿿' || it in '぀'..'ヿ' }) count++
                    i = if (end < 0) n else end + 3
                }
                c == '"' -> {
                    val body = StringBuilder()
                    i++
                    while (i < n && src[i] != '"') {
                        if (src[i] == '\\' && i + 1 < n) { body.append(src[i + 1]); i += 2 }
                        else if (src[i] == '$' && i + 1 < n && src[i + 1] == '{') {
                            // 模板表达式：跳过配平花括号，内层字面量另行计数不处理（现存保留项无此形态）
                            var depth = 1
                            i += 2
                            while (i < n && depth > 0) {
                                if (src[i] == '{') depth++ else if (src[i] == '}') depth--
                                i++
                            }
                        } else { body.append(src[i]); i++ }
                    }
                    i++
                    if (body.any { it in '一'..'鿿' || it in '぀'..'ヿ' }) count++
                }
                c == '\'' -> {
                    i++
                    while (i < n && src[i] != '\'') {
                        if (src[i] == '\\') i++
                        i++
                    }
                    i++
                }
                else -> i++
            }
        }
        return count
    }
}
