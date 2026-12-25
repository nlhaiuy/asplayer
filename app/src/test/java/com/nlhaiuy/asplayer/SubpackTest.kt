package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.core.OnlineSubRules
import com.nlhaiuy.asplayer.data.SubpackFailure
import com.nlhaiuy.asplayer.data.SubpackImportRow
import com.nlhaiuy.asplayer.data.decodeSubpackImportRows
import com.nlhaiuy.asplayer.data.encodeSubpackImportRows
import com.nlhaiuy.asplayer.core.SubpackRules
import com.nlhaiuy.asplayer.core.Subtitles
import com.nlhaiuy.asplayer.core.SubtitleSelection
import java.nio.charset.Charset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 本地字幕包规则：编号提取、音轨匹配、分卷分组、编码探测、ASS 解析。 */
class SubpackTest {

@Test
fun codeFromOuterNameAndNestedPath() {
// 单作包靠外层文件名
assertEquals("RJ01032464", SubpackRules.codeOf("RJ01032464.zip"))
// RJ+标题文件夹
assertEquals("RJ01004001", SubpackRules.codeOf("AI汉化/RJ01004001 标题/#1.本篇.lrc"))
// 包中包：最深一段编号优先于外层整合包名
assertEquals(
"BJ635795",
SubpackRules.codeOf("20261022[6090部]来春屋前置包/人工翻译/BJ635795.zip"),
)
assertNull(SubpackRules.codeOf("01.lrc"))
assertEquals("RJ138490", SubpackRules.codeOf("RJ138490/1.lrc"))
}

@Test
fun archiveAndSubtitleNames() {
assertEquals(true, SubpackRules.isArchiveName("a.zip"))
assertEquals(true, SubpackRules.isArchiveName("a.part1.rar"))
assertEquals(true, SubpackRules.isArchiveName("a.7z.001"))
assertEquals(false, SubpackRules.isArchiveName("a.lrc"))
assertEquals(true, SubpackRules.isSubtitleName("1.wav.vtt"))
assertEquals(true, SubpackRules.isSubtitleName("1.ass"))
assertEquals(false, SubpackRules.isSubtitleName("1.txt"))
}

@Test
fun matchExactNormalizedNumberSingle() {
val subs = listOf("01 秘密的开始.lrc", "02 秘密的蒙眼.lrc")
assertEquals("01 秘密的开始.lrc", SubpackRules.match("01 秘密的开始.mp3", subs))
// 双扩展名
assertEquals("1-带路.wav.vtt", SubpackRules.match("1-带路.mp3", listOf("1-带路.wav.vtt", "2-刷牙.wav.vtt")))
// 规范化：空格/标点差异
assertEquals("01_游乐园约会.lrc", SubpackRules.match("01 游乐园约会.wav", listOf("01_游乐园约会.lrc", "02_别的.lrc")))
// 轨道号
assertEquals("第2章 此身无法共鸣.lrc", SubpackRules.match("02.mp3", listOf("第1章 十三夜.lrc", "第2章 此身无法共鸣.lrc")))
// 整组一份整部共用
assertEquals("only.lrc", SubpackRules.match("whatever.mp3", listOf("only.lrc")))
// 多份且对不上
assertNull(SubpackRules.match("99.mp3", listOf("01.lrc", "02.lrc")))
}

@Test
fun volumeGrouping() {
val siblings = listOf("1DMP.zip.001", "1DMP.zip.002", "1DMP.zip.003", "other.zip")
val (volumes, missing) = SubpackRules.collectVolumes("1DMP.zip.001", siblings)
assertEquals(listOf("1DMP.zip.001", "1DMP.zip.002", "1DMP.zip.003"), volumes)
assertEquals(emptyList<Int>(), missing)

val (v2, m2) = SubpackRules.collectVolumes(
"pack.part1.rar",
listOf("pack.part1.rar", "pack.part3.rar"),
)
assertEquals(2, v2.size)
assertEquals(listOf(2), m2)

val (v3, m3) = SubpackRules.collectVolumes("single.zip", listOf("single.zip"))
assertEquals(listOf("single.zip"), v3)
assertEquals(emptyList<Int>(), m3)
}

@Test
fun decodeEncodings() {
assertEquals("字幕", SubpackRules.decodeText("字幕".toByteArray(Charsets.UTF_8)))
assertEquals(
"字幕",
SubpackRules.decodeText(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + "字幕".toByteArray(Charsets.UTF_8)),
)
assertEquals(
"简体字幕测试",
SubpackRules.decodeText("简体字幕测试".toByteArray(Charset.forName("GBK"))),
)
assertEquals(
"トラック1【プロローグ】",
SubpackRules.decodeText("トラック1【プロローグ】".toByteArray(Charset.forName("Shift_JIS"))),
)
}

@Test
fun parseAss() {
val ass = """
[Script Info]
Title: test
[Events]
Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text
Dialogue: 0,0:00:01.00,0:00:03.50,Default,,0,0,0,,{\pos(10,10)}你好\N世界,含逗号
Dialogue: 0,0:01:00.25,0:01:02.00,Default,,0,0,0,,第二句
""".trimIndent()
val cues = Subtitles.parse("a.ass", ass)
assertEquals(2, cues.size)
assertEquals(1000L, cues[0].startMs)
assertEquals(3500L, cues[0].endMs)
assertEquals("你好\n世界,含逗号", cues[0].text)
assertEquals(60250L, cues[1].startMs)
}

@Test
fun archiveKindByMagicNotExtension() {
// 1934 包实测：内层包扩展名写 .zip，实际是 RAR5/7z 魔数
assertEquals(
SubpackRules.ArchiveKind.RAR,
SubpackRules.archiveKind(byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x01, 0x00)),
)
assertEquals(
SubpackRules.ArchiveKind.RAR,
SubpackRules.archiveKind(byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x00)),
)
assertEquals(
SubpackRules.ArchiveKind.SEVEN_ZIP,
SubpackRules.archiveKind(byteArrayOf(0x37, 0x7A, 0xBC.toByte(), 0xAF.toByte(), 0x27, 0x1C)),
)
assertEquals(
SubpackRules.ArchiveKind.ZIP,
SubpackRules.archiveKind(byteArrayOf(0x50, 0x4B, 0x03, 0x04)),
)
assertNull(SubpackRules.archiveKind("[00:01.00]字幕".toByteArray()))
assertNull(SubpackRules.archiveKind(ByteArray(0)))
// docx 台本魔数是 zip，但不递归
assertTrue(SubpackRules.isDocumentName("RJ01000879 汉化台本.docx"))
assertFalse(SubpackRules.isDocumentName("RJ01000879.zip"))
}

@Test
fun subtitleKindByContent() {
assertEquals("lrc", SubpackRules.subtitleKind("[00:01.00]你好".toByteArray()))
assertEquals("srt", SubpackRules.subtitleKind("1\n00:00:01,000 --> 00:00:03,000\n你好".toByteArray()))
assertEquals("vtt", SubpackRules.subtitleKind("WEBVTT\n\n00:01.000 --> 00:03.000".toByteArray()))
assertEquals("ass", SubpackRules.subtitleKind("[Events]\nDialogue: 0,0:00:01.00".toByteArray()))
assertNull(SubpackRules.subtitleKind("普通文本说明".toByteArray()))
}

@Test
fun storageNameFixedLengthForLongNames() {
// 来春屋实测：超长日文音轨名单名超 255 字节，原始名落盘 ENAMETOOLONG
val longName = "3）ステージなんかより、アンタのおうち……そしてお膝の上は、" +
"あたしの特等席なんだから♪（ケツ揉み手マン、ケツシバき、クリ抓り、" +
"素股、オナニー指導、乳首责め、手マン、連続絶頂）.lrc"
assertTrue(longName.toByteArray(Charsets.UTF_8).size > 255)
val stored = SubpackRules.storageName("RJ01301467", longName, "hashA")
// 定长：64 位哈希 + 扩展名，远低于 255 字节上限
assertEquals(64 + 4, stored.length)
assertTrue(stored.endsWith(".lrc"))
assertTrue(stored.toByteArray(Charsets.UTF_8).size <= 255)
// 确定性：同一编号+原始名+同内容恒同名，多来源共享同一文件
assertEquals(stored, SubpackRules.storageName("RJ01301467", longName, "hashA"))
// 不同原始名/编号不撞名，特殊字符不进存储名
assertTrue(stored != SubpackRules.storageName("RJ01301467", "3）别的.lrc", "hashA"))
assertTrue(stored != SubpackRules.storageName("RJ01301468", longName, "hashA"))
val special = SubpackRules.storageName("RJ1", "a/b\\c:d*e?f\"g<h>i|j.srt", "hashA")
assertTrue(special.none { it in "/\\:*?\"<>|" })
assertTrue(special.endsWith(".srt"))
// 非字幕扩展名兜底 lrc
assertTrue(SubpackRules.storageName("RJ1", "无扩展名", "hashA").endsWith(".lrc"))
}

@Test
fun encryptedArchiveVerdict() {
// libarchive 原始值：负值=读条目前不知道/不支持判定，绝不能当加密
// （v2.0.807 把非零当真，每个包都被整包跳过导入 0 部）
assertFalse(SubpackRules.isEncryptedArchive(-2))
assertFalse(SubpackRules.isEncryptedArchive(-1))
assertFalse(SubpackRules.isEncryptedArchive(0))
assertTrue(SubpackRules.isEncryptedArchive(1))
}

@Test
fun multiSourcePickNewestAndDiagnose() {
val old = SubpackRules.SourceFiles(1L, "1934整合包.zip", 100L, listOf("01 本篇.lrc", "02 后篇.lrc"))
val new = SubpackRules.SourceFiles(2L, "来春屋整合包.zip", 200L, listOf("01 本篇.lrc", "02 后篇.lrc"))
// 同一作品多来源并存：默认最近导入的来源，旧来源保留
val picked = SubpackRules.pickSource("01 本篇.mp3", listOf(old, new))
assertEquals(2L, picked!!.first.packId)
assertEquals("01 本篇.lrc", picked.second)
// 新来源没匹配上时回落旧来源
val onlyOld = SubpackRules.SourceFiles(3L, "新包.zip", 300L, listOf("98 特典.lrc", "99 特典.lrc"))
assertEquals(1L, SubpackRules.pickSource("02 后篇.mp3", listOf(old, onlyOld))!!.first.packId)
// 诊断：有这部但音轨对不上，给出全部候选手动选
val diagnosis = SubpackRules.diagnose("77 不存在.mp3", listOf(old, new))
assertTrue(diagnosis.hasWork)
assertNull(diagnosis.matchedPack)
assertEquals(4, diagnosis.candidates.size)
// 包里没有这部
assertFalse(SubpackRules.diagnose("01.mp3", emptyList()).hasWork)
// 内容寻址（审计 2）：同内容同名（多来源共享），内容变化必换名，
// 在线更新永不原地覆写与本地包共享的文件
assertEquals(
SubpackRules.storageName("RJ1", "01.lrc", "hashA"),
SubpackRules.storageName("RJ1", "01.lrc", "hashA"),
)
assertTrue(
SubpackRules.storageName("RJ1", "01.lrc", "hashA") !=
SubpackRules.storageName("RJ1", "01.lrc", "hashB"),
)
// 导入选择器列压缩包含分卷，不列字幕
assertTrue(SubpackRules.isImportableName("a.zip"))
assertTrue(SubpackRules.isImportableName("a.zip.001"))
assertTrue(SubpackRules.isImportableName("a.part2.rar"))
assertFalse(SubpackRules.isImportableName("a.lrc"))
}

@Test
fun subtitleSelectionIdentity() {
// 本地包与在线AI共享同一落盘文件（地址相同）：靠包 id 标对行
val sharedUri = "file:///data/subs/abc.lrc"
val localKey = SubtitleSelection.packKey(7L, sharedUri)
val onlineKey = SubtitleSelection.packKey(9L, sharedUri)
val allUris = listOf(sharedUri, sharedUri)
assertTrue(SubtitleSelection.isSelected(localKey, sharedUri, localKey, sharedUri, allUris))
assertFalse(SubtitleSelection.isSelected(localKey, sharedUri, onlineKey, sharedUri, allUris))
assertTrue(SubtitleSelection.isSelected(onlineKey, sharedUri, onlineKey, sharedUri, allUris))
// 在线未下载占位恒不选中（下载中实际套用的还是别的来源）
val placeholder = SubtitleSelection.onlinePlaceholderKey(OnlineSubRules.Kind.MANUAL)
assertFalse(SubtitleSelection.isSelected(localKey, sharedUri, placeholder, "", allUris))
// 站内字幕按地址身份
val siteUrl = "https://api.asmr.one/sub/01.vtt"
assertTrue(
SubtitleSelection.isSelected(
SubtitleSelection.siteKey(siteUrl), siteUrl,
SubtitleSelection.siteKey(siteUrl), siteUrl, listOf(siteUrl),
),
)
// 旧手动记录无身份键：地址在菜单里唯一时标那行，共享地址不乱标
val legacyKey = SubtitleSelection.manualKey(sharedUri)
assertTrue(SubtitleSelection.isSelected(legacyKey, sharedUri, localKey, sharedUri, listOf(sharedUri)))
assertFalse(SubtitleSelection.isSelected(legacyKey, sharedUri, localKey, sharedUri, allUris))
// 无字幕不标任何行
assertFalse(SubtitleSelection.isSelected(null, null, localKey, sharedUri, allUris))
}

@Test
fun deletablePathsKeepsReferencedAndReserved() {
// 共享文件：仍有 DB 引用或被进行中导入预留时绝不删（审计 1/4）
val candidates = listOf("a.lrc", "b.lrc", "c.lrc", "b.lrc")
assertEquals(
listOf("c.lrc"),
SubpackRules.deletablePaths(
candidates,
referenced = setOf("a.lrc"),
reserved = setOf("b.lrc"),
),
)
assertEquals(
listOf("a.lrc", "b.lrc", "c.lrc"),
SubpackRules.deletablePaths(candidates, emptySet(), emptySet()),
)
}

@Test
fun tempPackIdAndHalfImportedPack() {
// 暂存临时 id 恒负且避开现有最小值（残留暂存行不碰撞）
assertEquals(-1L, SubpackRules.nextTempPackId(null))
assertEquals(-1L, SubpackRules.nextTempPackId(5L))
assertEquals(-4L, SubpackRules.nextTempPackId(-3L))
// 旧版半成品：本地包 works=0 却已有条目行；合法空包/在线包不判
assertTrue(SubpackRules.isHalfImportedPack("local", works = 0, rowCount = 10))
assertFalse(SubpackRules.isHalfImportedPack("local", works = 0, rowCount = 0))
assertFalse(SubpackRules.isHalfImportedPack("local", works = 3, rowCount = 10))
assertFalse(SubpackRules.isHalfImportedPack("online-ai", works = 0, rowCount = 10))
}

@Test
fun lastImportRowsRoundTripWithFailures() {
// 最近导入结果持久化往返：计数、整包错误、逐项失败明细都不丢
val rows = listOf(
SubpackImportRow(
name = "RJ01060773.zip", works = 1, files = 11,
dropped = 5, encrypted = 0, failed = 1, unchanged = 2,
failures = listOf(
SubpackFailure("无编号/01.lrc", "无编号丢弃"),
SubpackFailure("RJ01060773/02.lrc", "读取失败"),
),
),
SubpackImportRow(name = "坏包.zip", error = "导入失败：无法读取压缩包"),
)
assertEquals(rows, decodeSubpackImportRows(encodeSubpackImportRows(rows)))
// 旧档缺 failures 字段、坏行跳过，不整份丢
assertEquals(
listOf(SubpackImportRow(name = "a.zip", works = 2)),
decodeSubpackImportRows("""[{"name":"a.zip","works":2},{"works":9}]"""),
)
}
}
