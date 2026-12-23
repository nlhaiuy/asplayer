package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.ui.OnlineSubProbeRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 在线字幕源探针的纯逻辑：索引解析、zip 地址、拦截页标题。 */
class OnlineSubProbeTest {

    @Test
    fun parseIndexSources() {
        val index = OnlineSubProbeRules.parseIndex(
            """
            {"version":"20261213","updatedAt":"2026-12-18T00:00:00Z","sources":[
              {"key":"ai","label":"AI翻译","dir":"packages/","ids":["RJ01032464","BJ635795"]},
              {"key":"manual","label":"人工翻译","dir":"manual/","ids":["RJ138490"]}
            ]}
            """.trimIndent(),
        )
        assertEquals("20261213", index?.version)
        assertEquals("2026-12-18T00:00:00Z", index?.updatedAt)
        assertEquals(2, index?.sources?.size)
        assertEquals("ai", index?.sources?.get(0)?.key)
        assertEquals("packages/", index?.sources?.get(0)?.dir)
        assertEquals(listOf("RJ01032464", "BJ635795"), index?.sources?.get(0)?.ids)
        assertEquals(1, index?.sources?.get(1)?.ids?.size)
    }

    @Test
    fun parseIndexRejectsNonIndex() {
        assertNull(OnlineSubProbeRules.parseIndex("<html><title>Attention Required!</title></html>"))
        assertNull(OnlineSubProbeRules.parseIndex("""{"version":"1","sources":[]}"""))
        assertNull(OnlineSubProbeRules.parseIndex("""{"sources":[{"key":"ai","ids":[]}]}"""))
    }

    @Test
    fun zipUrlAndTitle() {
        assertEquals(
            "https://one.10071008.xyz/packages/RJ01032464.zip",
            OnlineSubProbeRules.zipUrl("packages/", "RJ01032464"),
        )
        assertEquals(
            "Attention Required! | Cloudflare",
            OnlineSubProbeRules.titleOf("<html><head><title>Attention Required! | Cloudflare</title></head>"),
        )
        assertNull(OnlineSubProbeRules.titleOf("""{"version":"1"}"""))
    }
}
