package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.core.AppJson
import com.nlhaiuy.asplayer.core.Emoe
import com.nlhaiuy.asplayer.core.SearchSyntax
import com.nlhaiuy.asplayer.core.SitePost
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EmoeTest {
    @Test
    fun pageAndPost() {
        val root = AppJson.parseToJsonElement(
            """{"works":[{"id":1781605,"title":"T","release":"2026-12-17","nsfw":true,
            "circle":{"id":1,"name":"C"},"vas":[{"id":"x","name":"V"}],"tags":[]}],
            "pagination":{"currentPage":1,"pageSize":12,"totalCount":12788},"librarySource":"all"}"""
        ) as JsonObject
        val page = Emoe.parsePage(root)
        assertTrue(page.hasNext)
        val p = page.items.single()
        assertEquals("emoe:1781605", p.key)
        assertEquals("RJ01781605", p.code)
        assertEquals("C", p.circle)
        assertEquals("V", p.cv)
        assertEquals("https://asmr.emoe.top/api/cover/1781605?type=main", p.cover)
        assertTrue(p.coverFallbacks.single().contains("RJ01782000/RJ01781605_img_main.jpg"))
    }

    @Test
    fun detailSourcesAndSubtitle() {
        val work = AppJson.parseToJsonElement(
            """{"id":1744332,"title":"W","release":"2026-01-31","circle":{"name":"C"},
            "vas":[],"tags":[{"name":"ASMR"},{"name":"ASMR"}]}"""
        ) as JsonObject
        val tracks = AppJson.parseToJsonElement(
            """[{"type":"folder","title":"BonusTrack","children":[
              {"type":"audio","title":"Bonus.mp3","source":"asmr-one","directSource":"asmr-one",
               "mediaStreamUrl":"https://raw.kiko-play-niptan.one/media/stream/x/Bonus.mp3"},
              {"type":"text","title":"Bonus.vtt","mediaStreamUrl":"https://raw.kiko-play-niptan.one/media/stream/x/Bonus.vtt"}]},
             {"type":"audio","title":"01","source":"online","mediaStreamUrl":"/api/online/hls/1744332/0"},
             {"type":"image","title":"cover.png","mediaStreamUrl":"https://raw.kiko-play-niptan.one/x/cover.png"}]"""
        ) as JsonArray
        val d = Emoe.detail(work, tracks, SitePost(key = "emoe:1744332"), token = "jwt123")!!
        assertEquals(2, d.streams.size)
        assertEquals("Bonus.mp3", d.streams[0].label)
        assertEquals("BonusTrack", d.streams[0].folder)
        assertEquals("ASMRONE", d.streams[0].source)
        assertTrue(d.streams[0].subtitleUrl!!.endsWith("Bonus.vtt"))
        assertFalse(d.streams[0].url.contains("token="))
        assertEquals("ASMR18", d.streams[1].source)
        assertEquals("https://asmr.emoe.top/api/online/hls/1744332/0?token=jwt123", d.streams[1].url)
        assertEquals(1, d.images.size)
        assertEquals(listOf("ASMR"), d.tags.map { it.name })
    }

    @Test
    fun mediaUrlToken() {
        // 同源媒体拼令牌，已有查询参数用 &，旧令牌替换不叠加
        assertEquals(
            "https://asmr.emoe.top/api/media/stream/abc?token=new",
            Emoe.mediaUrl("https://asmr.emoe.top/api/media/stream/abc?token=old", "new"),
        )
        assertEquals(
            "https://asmr.emoe.top/api/cover/1?type=sam&token=new",
            Emoe.mediaUrl("https://asmr.emoe.top/api/cover/1?type=sam", "new"),
        )
        // 外站直链与无令牌不动，令牌不外泄
        assertEquals("https://raw.kiko-play-niptan.one/x.mp3", Emoe.mediaUrl("https://raw.kiko-play-niptan.one/x.mp3", "new"))
        assertEquals("https://asmr.emoe.top/api/online/hls/1/0", Emoe.mediaUrl("https://asmr.emoe.top/api/online/hls/1/0", null))
    }

    @Test
    fun sourceFilterAndMeta() {
        assertEquals(listOf("all", "local", "asmr18", "asmr-one"), Emoe.sourceFilters.map { it.key })
        assertEquals(com.nlhaiuy.asplayer.core.UiText.Res(R.string.tab_local), Emoe.sourceLabel("local"))
        assertEquals(com.nlhaiuy.asplayer.core.UiText.Raw("ASMR18"), Emoe.sourceLabel("online"))
        val root = AppJson.parseToJsonElement(
            """{"works":[{"id":1700041,"title":"T","release":"2026-12-17","nsfw":true,
            "dl_count":12,"rate_average_2dp":4.68,"rate_count":79,"lyric_status":"x",
            "memo":{"totalDuration":3600},"circle":{"id":1,"name":"C"},"vas":[],"tags":[{"id":6,"name":"ASMR"}]}],
            "pagination":{"currentPage":1,"totalCount":5841},"librarySource":"local"}"""
        ) as JsonObject
        val p = Emoe.parsePage(root, "local") { if (it is com.nlhaiuy.asplayer.core.UiText.Res) "本地" else (it as? com.nlhaiuy.asplayer.core.UiText.Raw)?.text }.items.single()
        assertEquals("本地", p.source)
        assertEquals(4.68, p.rating, 0.001)
        assertEquals(12L, p.downloads)
        assertEquals(3600L, p.durationSec)
        assertTrue(p.hasSubtitle)
        assertEquals(listOf("ASMR"), p.tags)
    }

    @Test
    fun coverFallbackToOriginal() {
        // 繁中版 RJ01729144 本号图床 404，原版 RJ01477152 有封面（2026-12-21 实测）
        val root = AppJson.parseToJsonElement(
            """{"works":[{"id":1729144,"title":"T","original_work_id":1477152,
            "relatedWorks":[{"id":1477152,"name":"原版"},{"id":1729144,"name":"繁中版"}]}],
            "pagination":{"currentPage":1,"totalCount":1}}"""
        ) as JsonObject
        val p = Emoe.parsePage(root).items.single()
        assertEquals("https://asmr.emoe.top/api/cover/1729144?type=main", p.cover)
        assertEquals(2, p.coverFallbacks.size)
        assertTrue(p.coverFallbacks[0].contains("RJ01729144_img_main.jpg"))
        assertTrue(p.coverFallbacks[1].contains("RJ01477152_img_main.jpg"))
        val d = Emoe.detail(
            AppJson.parseToJsonElement(
                """{"id":1729144,"title":"T","original_work_id":1477152,
                "relatedWorks":[{"id":1477152,"name":"原版"}]}"""
            ) as JsonObject,
            JsonArray(emptyList()), p,
        )!!
        assertTrue(d.coverFallbacks.last().contains("RJ01477152_img_main.jpg"))
    }

    @Test
    fun oldWorkCoverCode() {
        // 百万以下旧作番号 6 位，补成 8 位（RJ00246205）DLsite 图床 404（2026-12-29 实测）
        assertEquals("RJ246205", Emoe.code(246205))
        assertEquals("RJ403038", Emoe.code(403038))
        assertEquals("RJ01463029", Emoe.code(1463029))
        val root = AppJson.parseToJsonElement(
            """{"works":[{"id":246205,"title":"T"}],"pagination":{"currentPage":1,"totalCount":1}}"""
        ) as JsonObject
        val old = Emoe.parsePage(root, token = "jwt").items.single()
        assertEquals("https://asmr.emoe.top/api/cover/246205?type=main&token=jwt", old.cover)
        assertTrue(old.coverFallbacks.single().contains("RJ247000/RJ246205_img_main.jpg"))
    }

    @Test
    fun apiCoverFieldFirst() {
        // 接口给 mainCoverUrl 就用它（同源带令牌），图床只作回退
        val root = AppJson.parseToJsonElement(
            """{"works":[{"id":403038,"title":"T","mainCoverUrl":"/api/cover/403038?type=main",
            "samCoverUrl":"/api/cover/403038?type=sam"}],"pagination":{"currentPage":1,"totalCount":1}}"""
        ) as JsonObject
        val p = Emoe.parsePage(root, token = "jwt").items.single()
        assertEquals("https://asmr.emoe.top/api/cover/403038?type=main&token=jwt", p.cover)
        assertTrue(p.coverFallbacks.any { it.contains("RJ403038_img_main.jpg") })
    }

    @Test
    fun unknownSourceKeptAndEmpty() {
        assertEquals(com.nlhaiuy.asplayer.core.UiText.Raw("other"), Emoe.sourceLabel("other"))
        assertNull(Emoe.sourceLabel(null))
        val page = Emoe.parsePage(AppJson.parseToJsonElement("""{"works":[],"pagination":{"currentPage":1,"totalCount":0}}""") as JsonObject)
        assertFalse(page.hasNext)
        assertTrue(page.items.isEmpty())
    }

    @Test
    fun loginAndMeParsing() {
        val ok = AppJson.parseToJsonElement(
            """{"token":"abc","user":{"name":"u1","group":"user"}}"""
        ) as JsonObject
        val login = Emoe.parseLogin(ok, "fallback")!!
        assertEquals("abc", login.token)
        assertEquals("u1", login.name)
        assertEquals("u1", Emoe.parseMe(ok))

        val bad = AppJson.parseToJsonElement("""{"error":"用户名或密码错误."}""") as JsonObject
        assertNull(Emoe.parseLogin(bad, "u1"))
        assertEquals("用户名或密码错误.", Emoe.errorOf(bad))

        // 游客 /api/auth/me 实测形状：auth=true 但 guest=true，不能当已登录
        val guest = AppJson.parseToJsonElement(
            """{"user":{"name":"游客","group":"guest"},"auth":true,"role":"guest","guest":true}"""
        ) as JsonObject
        assertNull(Emoe.parseMe(guest))
        assertNull(Emoe.parseLogin(guest, "游客"))
    }

    @Test
    fun reviewsAndHistoryParsing() {
        val root = AppJson.parseToJsonElement(
            """{"works":[{"id":100,"title":"A"},{"id":200,"title":"B","progress":"listened"}],
            "pagination":{"currentPage":1,"pageSize":20,"totalCount":25}}"""
        ) as JsonObject
        val page = Emoe.parseReviews(root, "marked")
        assertTrue(page.hasNext)
        // 没带 progress 的用筛选档位补，带了的以作品自带为准
        assertEquals(listOf("marked", "listened"), page.items.map { it.progress })

        val history = Emoe.parseHistory(
            AppJson.parseToJsonElement(
                """[{"id":100,"title":"A"},{"work":{"id":200,"title":"B"}},{"id":300},{"id":100,"title":"A"}]"""
            )
        )
        assertEquals(listOf("emoe:100", "emoe:200", "emoe:300"), history.map { it.key })
        assertEquals("RJ000300", history[2].title)
        assertTrue(Emoe.parseHistory(AppJson.parseToJsonElement("""[]""")).isEmpty())
        assertTrue(
            Emoe.parseHistory(
                AppJson.parseToJsonElement("""{"works":[],"pagination":{"currentPage":1,"totalCount":0}}""")
            ).isEmpty()
        )
    }

    @Test
    fun multiSourceDirectoryOrder() {
        // 两来源根目录去掉、同目录合并；组按目录自然序（01 在 03 前），组内按序号
        val work = AppJson.parseToJsonElement(
            """{"id":251330,"title":"W","vas":[],"tags":[]}"""
        ) as JsonObject
        val tracks = AppJson.parseToJsonElement(
            """[{"type":"folder","title":"asmr18 在线","children":[
              {"type":"audio","title":"全編","source":"online","mediaStreamUrl":"/api/online/hls/251330/0"}]},
             {"type":"folder","title":"asmr.one 在线","children":[
              {"type":"folder","title":"03_サンプル","children":[
                {"type":"audio","title":"2_b.wav","source":"asmr-one","mediaStreamUrl":"https://x/2.wav"},
                {"type":"audio","title":"1_a.wav","source":"asmr-one","mediaStreamUrl":"https://x/1.wav"}]},
              {"type":"folder","title":"01_wave","children":[
                {"type":"audio","title":"Part2.wav","source":"asmr-one","mediaStreamUrl":"https://x/p2.wav"},
                {"type":"audio","title":"Part1.wav","source":"asmr-one","mediaStreamUrl":"https://x/p1.wav"}]}]}]"""
        ) as JsonArray
        val d = Emoe.detail(work, tracks, SitePost(key = "emoe:251330"))!!
        assertEquals(
            listOf("01_wave/Part1.wav", "01_wave/Part2.wav", "03_サンプル/1_a.wav", "03_サンプル/2_b.wav", "/全編"),
            d.streams.map { "${it.folder}/${it.label}" },
        )
    }

    @Test
    fun historyBodyShape() {
        // 2026-12-21 真账号实测：PUT /api/histroy 体 {work_id, state:{queue,index,seconds}}
        val body = Emoe.historyBody(1729144, listOf("Track 1", "Track 2"), 1, 5)
        assertEquals(
            """{"work_id":1729144,"state":{"queue":[{"title":"Track 1","hash":"Track 1"},""" +
                """{"title":"Track 2","hash":"Track 2"}],"index":1,"seconds":5}}""",
            body.toString(),
        )
    }

    @Test
    fun advanceConditionsAndKeywordShape() {
        // 2026-12-21 实测：标签「姐妹」id=268 高级条件 91 条（普通词 361 条），
        // 声优 id 是 uuid 字符串，社团 id 数字，番号 t=5，模糊关键词 t=1
        val text = SearchSyntax.token("tag", "姐妹", "268") + " " +
            SearchSyntax.token("va", "餅梨あむ", "d0794caa-b81f-509c-b7cd-3f7e8cad93ca") + " " +
            SearchSyntax.token("circle", "コロコエ", "45637") + " 催眠 RJ01729144"
        val conditions = Emoe.conditions(text)
        assertEquals(listOf(3, 2, 4, 1, 5), conditions.map { it.t })
        assertEquals(
            """[{"t":3,"d":268,"name":"姐妹"},""" +
                """{"t":2,"d":"d0794caa-b81f-509c-b7cd-3f7e8cad93ca","name":"餅梨あむ"},""" +
                """{"t":4,"d":45637,"name":"コロコエ"},""" +
                """{"t":1,"d":"催眠","name":"催眠"},""" +
                """{"t":5,"d":"RJ01729144","name":"RJ01729144"}]""",
            Emoe.advanceKeyword(conditions),
        )
        // 芯片显示名不带 id，删芯片/回车关键词芯片形状
        assertEquals("姐妹", SearchSyntax.parse(text).first().value)
        assertEquals("268", SearchSyntax.parse(text).first().id)
        assertEquals(
            listOf(Emoe.Condition(1, "催眠", "催眠")),
            Emoe.conditions(SearchSyntax.token("kw", "催眠")),
        )
        assertEquals(
            listOf(Emoe.Condition(5, "RJ01729144", "RJ01729144")),
            Emoe.conditions(SearchSyntax.token("code", "rj01729144")),
        )
        // 没带 id 的标签芯片退回模糊；旧分类路径转芯片带 id
        assertEquals(
            listOf(Emoe.Condition(1, "姐妹", "姐妹")),
            Emoe.conditions(SearchSyntax.token("tag", "姐妹")),
        )
        assertEquals(
            listOf(Emoe.Condition(3, "268", "姐妹")),
            Emoe.conditions(Emoe.termToken("tag/268", "姐妹")!!),
        )
        assertNull(Emoe.termToken("series/1", "x"))
        assertTrue(Emoe.conditions("").isEmpty())
        assertTrue(Emoe.isCode("RJ01729144"))
        assertFalse(Emoe.isCode("姐妹"))
    }

    @Test
    fun catalogParsing() {
        val tags = Emoe.parseCatalog(
            "tag",
            AppJson.parseToJsonElement("""[{"id":268,"name":"姐妹","count":91},{"name":"无id"}]"""),
        )
        assertEquals(1, tags.size)
        assertEquals("268", tags.single().id)
        assertEquals(91L, tags.single().count)
        val vas = Emoe.parseCatalog(
            "va",
            AppJson.parseToJsonElement("""[{"id":"d0794caa-b81f-509c-b7cd-3f7e8cad93ca","name":"餅梨あむ","count":556}]"""),
        )
        assertEquals("d0794caa-b81f-509c-b7cd-3f7e8cad93ca", vas.single().id)
        assertTrue(Emoe.parseCatalog("tag", null).isEmpty())
    }
}
