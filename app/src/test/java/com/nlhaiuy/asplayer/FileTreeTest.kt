package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.core.AppJson
import com.nlhaiuy.asplayer.core.Emoe
import com.nlhaiuy.asplayer.core.FileTree
import com.nlhaiuy.asplayer.core.OnlineNode
import com.nlhaiuy.asplayer.core.OnlineTracks
import com.nlhaiuy.asplayer.core.OnlineWork
import com.nlhaiuy.asplayer.core.SitePost
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 大文件作品适配的合成样本：结构与数量照 2026-12-21 探查的两部作品
 * （RJ01263522 总集篇、RJ01632789 特典壁纸），名字用合成名。
 */
class FileTreeTest {
    private fun work() = OnlineWork(
        id = 1, title = "W", code = "RJ00000001", circle = "C", voices = listOf("V"),
        tags = emptyList(), release = null, downloads = 0, rating = 0.0, ratingCount = 0,
        hasSubtitle = true, durationSec = 0, editions = emptyList(),
    )

    private fun file(name: String, kind: String = "audio") =
        OnlineNode.File(name, kind, "https://x/$name", 100, 60)

    private fun folder(name: String, children: List<OnlineNode>) = OnlineNode.Folder(name, children)

    private fun audios(prefix: String, count: Int, ext: String, subtitles: Boolean = true): List<OnlineNode> =
        (1..count).flatMap { i ->
            val name = "$prefix%02d.$ext".format(i)
            listOf(file(name)) + if (subtitles) listOf(file("$name.vtt", "text")) else emptyList()
        }

    /** RJ01263522 型：6 子作品 × 四套版本 + 附赠 + 翻译台本树，图片 18。 */
    private fun compilationTree(): List<OnlineNode> {
        val subWorks = (1..6).map { s ->
            folder(
                "子作品$s",
                listOf(
                    folder(
                        "1.音声文件",
                        audios("t", 7, "mp3") + listOf(
                            folder("无SE", audios("t", 7, "mp3")),
                            folder("无手柄音", audios("t", 6, "mp3")),
                            folder("WAV", audios("t", 7, "wav")),
                        ),
                    ),
                    folder("2.插画", (1..if (s == 3) 3 else 2).map { file("img$it.jpg", "image") }),
                    file("台本.txt", "text"),
                ),
            )
        }
        val main = folder(
            "总集篇",
            subWorks + listOf(
                folder(
                    "7.附赠",
                    listOf(
                        file("bonus.mp3"), file("bonus.mp3.vtt", "text"),
                        file("bonus.wav"), file("bonus.wav.vtt", "text"),
                    ) +
                        folder("插画", (1..4).map { file("b$it.png", "image") }),
                ),
                file("包装.jpg", "image"),
            ),
        )
        val translationCounts = listOf(26, 28, 29, 27, 26, 27)
        val translation = folder(
            "大家一起来翻译_台本",
            listOf(
                folder(
                    "总集篇",
                    translationCounts.mapIndexed { i, count ->
                        folder("子作品${i + 1}", (1..count).map { file("s$it.txt", "text") })
                    },
                ),
            ),
        )
        return listOf(main, translation)
    }

    @Test
    fun compilationSectionsAndDefault() {
        val nodes = compilationTree()
        val groups = OnlineTracks.groups(work(), nodes, "cover")
        // 6 子作品 × 4 版本组 + 附赠同名 mp3/wav 拆 2 组
        assertEquals(26, groups.size)
        val sections = FileTree.sections(groups.map { OnlineTracks.groupInfo(it) })
        assertEquals(
            listOf("子作品1", "子作品2", "子作品3", "子作品4", "子作品5", "子作品6", "7.附赠"),
            sections.map { it.label },
        )
        assertTrue(sections.last().bonus)
        // 节内音质序：WAV 在前，其次 mp3 原版，无音效版靠后；默认组是第一子作品 WAV
        val first = sections.first().groupPaths
        assertTrue(first[0].endsWith("WAV"))
        assertTrue(first[1].endsWith("1.音声文件"))
        assertEquals(first[0], groups.first().path)
        // 每首音频都配到同名 vtt
        assertTrue(groups.flatMap { it.tracks }.all { it.subtitleUri != null })
        // 图片 18 张按文件夹分组
        val imageGroups = OnlineTracks.imageGroups(nodes)
        assertEquals(18, imageGroups.sumOf { it.urls.size })
        assertEquals(8, imageGroups.size)
        // 台本：翻译树合并进对应子作品节
        val docs = OnlineTracks.documents(nodes)
        val docGroups = FileTree.documentGroups(docs, sections.map { it.label }.toSet())
        val sub1 = docGroups.first { (it.label as? com.nlhaiuy.asplayer.core.UiText.Raw)?.text == "子作品1" }
        assertEquals(26 + 1, sub1.docs.size)
    }

    /** RJ01632789 型：主曲目五套版本 + 特典 875 文件，图片 729，pdf 4。 */
    private fun bonusTree(): List<OnlineNode> {
        val wallpaper = listOf("iphone_1287x2778", "smartphone_1080x2400", "android_1440x3216").map { res ->
            folder(res, (1..196).map { file("w%03d.jpg".format(it), "image") })
        }
        return listOf(
            folder("01：mp3", audios("t", 18, "mp3")),
            folder("02：wav", audios("t", 18, "wav")),
            folder("03：SEcut", audios("t", 17, "mp3") + audios("t", 17, "wav")),
            folder("04：带字幕音频视频", (1..18).map { file("v%02d.mp4".format(it), "video") }),
            folder(
                "05：特典",
                listOf(
                    folder("02：手机壁纸", wallpaper),
                    folder("高画质封面图", (1..140).map { file("c%03d.jpg".format(it), "image") }),
                    folder(
                        "03：闹钟音频",
                        listOf(
                            folder("01_mp3", audios("a", 22, "mp3", subtitles = false)),
                            folder("02_wav", audios("a", 22, "wav", subtitles = false)),
                        ),
                    ),
                    folder("05：闹钟音频视频", (1..22).map { file("av%02d.mp4".format(it), "video") }),
                    folder("动态壁纸", (1..24).map { file("d%02d.mp4".format(it), "video") }),
                    folder("促销视频", (1..18).map { file("p%02d.mp4".format(it), "video") }),
                    folder("LyRiCs", (1..35).map { file("t%02d.lrc".format(it), "text") }),
                    folder("说明书", (1..4).map { file("doc$it.pdf", "other") }),
                ),
            ),
            file("说明.txt", "text"),
            file("注意.txt", "text"),
            file("封面.jpg", "image"),
        )
    }

    @Test
    fun bonusSectionsImagesAndPdf() {
        val nodes = bonusTree()
        val groups = OnlineTracks.groups(work(), nodes, "cover")
        val sections = FileTree.sections(groups.map { OnlineTracks.groupInfo(it) })
        // 版本节按音质序（wav > SEcut 混组 > mp3 > 视频），特典节最后不窜前
        assertEquals(
            listOf("02：wav", "03：SEcut", "01：mp3", "04：带字幕音频视频", "05：特典"),
            sections.map { it.label },
        )
        assertEquals("02：wav", groups.first().path)
        // 图片 729：壁纸三分辨率各 196 不合并 + 高画质封面 140 + 根目录 1
        val imageGroups = OnlineTracks.imageGroups(nodes)
        assertEquals(729, imageGroups.sumOf { it.urls.size })
        assertEquals(listOf(196, 196, 196, 140, 1), imageGroups.map { it.urls.size }.sortedDescending())
        assertTrue(imageGroups.any { (it.label as? com.nlhaiuy.asplayer.core.UiText.Raw)?.text?.contains("android_1440x3216") == true })
        // pdf 进文档节
        val docs = OnlineTracks.documents(nodes)
        assertEquals(4, docs.count { it.name.endsWith(".pdf") })
        assertEquals(2, docs.count { it.name.endsWith(".txt") })
    }

    @Test
    fun normalWorkUnchanged() {
        val nodes = listOf(
            folder("MP3", audios("t", 3, "mp3")),
            folder("WAV", audios("t", 3, "wav")),
            folder("插画", (1..5).map { file("i$it.jpg", "image") }),
        )
        val groups = OnlineTracks.groups(work(), nodes, "cover")
        // 与旧全局音质序一致：WAV 组在前作默认
        assertEquals(listOf("WAV", "MP3"), groups.map { it.path })
        val sections = FileTree.sections(groups.map { OnlineTracks.groupInfo(it) })
        assertTrue(sections.none { it.groupPaths.size >= 2 })
        val imageGroups = OnlineTracks.imageGroups(nodes)
        assertEquals(1, imageGroups.size)
        assertEquals(5, imageGroups.single().urls.size)
    }

    @Test
    fun subtitleIndexKeepsPriorityRules() {
        // 字幕在其他文件夹；同名多份时中文路径优先；wav.vtt 可配 mp3
        val nodes = listOf(
            folder("MP3", listOf(file("01.mp3"), file("02.mp3"))),
            folder("subs", listOf(OnlineNode.File("01.mp3.vtt", "text", "https://x/jp.vtt", 1, 0))),
            folder("中文字幕", listOf(OnlineNode.File("01.mp3.vtt", "text", "https://x/zh.vtt", 1, 0))),
            folder("其他", listOf(file("02.wav.vtt", "text"))),
        )
        val groups = OnlineTracks.groups(work(), nodes, "cover")
        val tracks = groups.single().tracks
        assertEquals("https://x/zh.vtt", tracks[0].subtitleUri)
        assertEquals("01.mp3.vtt", tracks[0].subtitleName)
        assertEquals("02.wav.vtt", tracks[1].subtitleName)
    }

    @Test
    fun effectsRankVariants() {
        assertEquals(2, FileTree.effectsRank("03：SEcut"))
        assertEquals(2, FileTree.effectsRank("无手柄音"))
        assertEquals(2, FileTree.effectsRank("mp3/SEなし"))
        assertEquals(0, FileTree.effectsRank("有音效"))
        assertEquals(1, FileTree.effectsRank("01：mp3"))
        assertEquals(7, FileTree.qualityOf("a.flac"))
        assertTrue(FileTree.qualityOf("a.wav") > FileTree.qualityOf("a.mp3"))
        assertTrue(FileTree.qualityOf("a.mp3") > FileTree.qualityOf("a.opus"))
        assertTrue(FileTree.qualityOf("a.opus") > FileTree.qualityOf("a.m4a"))
        assertTrue(FileTree.qualityOf("a.m4a") > FileTree.qualityOf("a.aac"))
    }

    @Test
    fun emoeDetailGroupsImagesDocumentsAndOrder() {
        val workJson = AppJson.parseToJsonElement(
            """{"id":123,"title":"W","vas":[],"tags":[]}""",
        ) as JsonObject
        val tracks = AppJson.parseToJsonElement(
            """[{"type":"folder","title":"01_mp3","children":[
                 {"type":"audio","title":"01.mp3","source":"asmr-one","mediaStreamUrl":"https://x/01.mp3"}]},
                {"type":"folder","title":"02_wav","children":[
                 {"type":"audio","title":"01.wav","source":"asmr-one","mediaStreamUrl":"https://x/01.wav"}]},
                {"type":"folder","title":"特典","children":[
                 {"type":"audio","title":"bonus.wav","source":"asmr-one","mediaStreamUrl":"https://x/b.wav"},
                 {"type":"other","title":"说明书.pdf","mediaStreamUrl":"https://x/doc.pdf"},
                 {"type":"folder","title":"壁纸","children":[
                   {"type":"image","title":"w1.jpg","mediaStreamUrl":"https://x/w1.jpg"},
                   {"type":"image","title":"w2.jpg","mediaStreamUrl":"https://x/w2.jpg"}]}]}]""",
        ) as JsonArray
        val d = Emoe.detail(workJson, tracks, SitePost(key = "emoe:123"))!!
        // 默认播放序：wav 版本在前，特典靠后
        assertEquals(listOf("02_wav", "01_mp3", "特典"), d.streams.map { it.folder })
        assertEquals(1, d.documents.size)
        assertEquals("说明书.pdf", d.documents.single().name)
        assertEquals(1, d.imageGroups.size)
        assertEquals(2, d.imageGroups.single().urls.size)
        assertTrue((d.imageGroups.single().label as? com.nlhaiuy.asplayer.core.UiText.Raw)?.text?.contains("壁纸") == true)
    }

    /** RJ01446665 型：mp3/wav 两夹内部镜像（SEあり/なし+単独），おまけ靠后。 */
    @Test
    fun formatSectionsSortedByQuality() {
        fun version(ext: String) = listOf(
            folder("SEなし", audios("t", 15, ext) + folder("単独", audios("s", 8, ext))),
            folder("SEあり", audios("t", 15, ext) + folder("単独", audios("s", 8, ext))),
        )
        val nodes = listOf(
            folder("mp3", version("mp3")),
            folder("wav", version("wav")),
            folder("おまけ", audios("b", 3, "wav", subtitles = false)),
            file("readme.txt", "text"),
        )
        val groups = OnlineTracks.groups(work(), nodes, "cover")
        val sections = FileTree.sections(groups.map { OnlineTracks.groupInfo(it) })
        // 格式节按音质序：wav 节在 mp3 节前，おまけ最后
        assertEquals(listOf("wav", "mp3", "おまけ"), sections.map { it.label })
        assertTrue(sections.last().bonus)
        // 默认组落 wav 节第一组，节内有音效优先
        assertEquals("wav/SEあり", groups.first().path)
        assertEquals(46, sections[0].trackCount)
        assertEquals(46, sections[1].trackCount)
    }

    /** RJ01308037 型：格式嵌在文件夹名里（01_正篇mp3/02_正篇wav）与无SE多组节、特典并列。 */
    @Test
    fun embeddedFormatSectionsSortedByQuality() {
        fun tracks(ext: String, suffix: String = ""): List<OnlineNode> =
            (1..7).flatMap { i ->
                val name = "Tr_%02d$suffix.$ext".format(i)
                listOf(file(name), file("$name.vtt", "text"))
            }
        val nodes = listOf(
            folder(
                "作品",
                listOf(
                    folder("01_正篇mp3", tracks("mp3")),
                    folder("02_正篇wav", tracks("wav")),
                    folder(
                        "03_正篇无SE",
                        listOf(
                            folder("01_正篇mp3_无SE差分", tracks("mp3", "_无SE")),
                            folder("02_正篇wav_无SE差分", tracks("wav", "_无SE")),
                        ),
                    ),
                    folder("04_封面插画", (1..3).map { file("c$it.jpg", "image") }),
                    folder("05_介绍图像", (1..4).map { file("d$it.jpg", "image") }),
                    folder(
                        "06_特典",
                        listOf(
                            folder("01_mp3", listOf(file("loop.mp3"))),
                            folder("02_wav", listOf(file("loop.wav"))),
                            file("PV.mp4", "video"),
                        ),
                    ),
                ),
            ),
        )
        val groups = OnlineTracks.groups(work(), nodes, "cover")
        val sections = FileTree.sections(groups.map { OnlineTracks.groupInfo(it) })
        // 格式嵌名节按音质序互换位置，无SE节位置不动，特典最后
        assertEquals(
            listOf("02_正篇wav", "01_正篇mp3", "03_正篇无SE", "06_特典"),
            sections.map { it.label },
        )
        assertTrue(sections.last().bonus)
        // 默认组落正篇 wav；无SE节内 wav 差分在 mp3 差分前
        assertEquals("作品/02_正篇wav", groups.first().path)
        assertEquals(
            listOf("作品/03_正篇无SE/02_正篇wav_无SE差分", "作品/03_正篇无SE/01_正篇mp3_无SE差分"),
            sections[2].groupPaths,
        )
        // 嵌名判定守卫：节名格式与节内格式对不上、子作品名不算
        assertEquals(5, FileTree.embeddedFormatQuality("01_正篇mp3", listOf(5)))
        assertEquals(null, FileTree.embeddedFormatQuality("01_正篇mp3", listOf(6)))
        assertEquals(null, FileTree.embeddedFormatQuality("子作品1", listOf(6, 5)))
        assertEquals(null, FileTree.embeddedFormatQuality("mp3とwav", listOf(5, 6)))
    }

    /** RJ01720281 型：无文件夹，根目录 6 首 mp3+wav 同名混排 + 图片 9。 */
    @Test
    fun rootMixedFormatsSplitByFormat() {
        val nodes = (1..6).flatMap { i ->
            listOf(file("file$i.mp3"), file("file$i.wav"))
        } + (1..9).map { file("img$it.png", "image") }
        val groups = OnlineTracks.groups(work(), nodes, "cover")
        // 按格式拆两组，WAV 在前作默认，每组 6 首不串版
        assertEquals(2, groups.size)
        assertEquals(listOf(" · WAV", " · MP3"), groups.map { it.path })
        assertTrue(groups.all { it.tracks.size == 6 })
        assertTrue(groups[0].tracks.all { it.fileName.endsWith(".wav") })
        assertTrue(groups[1].tracks.all { it.fileName.endsWith(".mp3") })
        val sections = FileTree.sections(groups.map { OnlineTracks.groupInfo(it) })
        assertEquals(1, sections.size)
        assertEquals("", sections.single().label)
        assertEquals(9, OnlineTracks.imageGroups(nodes).sumOf { it.urls.size })
    }

    @Test
    fun lowCoverageMixedFormatsNotSplit() {
        // 不同曲目真混格式：同名覆盖率低，保持一组不打散曲序
        val nodes = listOf(file("01.mp3"), file("02.wav"), file("03.mp3"), file("04.flac"))
        val groups = OnlineTracks.groups(work(), nodes, "cover")
        assertEquals(1, groups.size)
        assertEquals(4, groups.single().tracks.size)
        // 同名占多数才拆：3 对同名 + 1 首独有 mp3
        val mostly = (1..3).flatMap { i -> listOf(file("t$i.mp3"), file("t$i.wav")) } + file("ex.mp3")
        val splitGroups = OnlineTracks.groups(work(), mostly, "cover")
        assertEquals(2, splitGroups.size)
        assertEquals(3, splitGroups[0].tracks.size)
        assertEquals(4, splitGroups[1].tracks.size)
    }

    @Test
    fun emoeRootMixedFormatsSplit() {
        val workJson = AppJson.parseToJsonElement(
            """{"id":456,"title":"W","vas":[],"tags":[]}""",
        ) as JsonObject
        val tracks = AppJson.parseToJsonElement(
            """[{"type":"audio","title":"01.mp3","mediaStreamUrl":"https://x/01.mp3"},
                {"type":"audio","title":"01.wav","mediaStreamUrl":"https://x/01.wav"},
                {"type":"audio","title":"02.mp3","mediaStreamUrl":"https://x/02.mp3"},
                {"type":"audio","title":"02.wav","mediaStreamUrl":"https://x/02.wav"}]""",
        ) as JsonArray
        val d = Emoe.detail(workJson, tracks, SitePost(key = "emoe:456"))!!
        // 根目录混排拆组：wav 组在前，folder 带后缀使队列独立
        assertEquals(listOf(" · WAV", " · WAV", " · MP3", " · MP3"), d.streams.map { it.folder })
    }
}
