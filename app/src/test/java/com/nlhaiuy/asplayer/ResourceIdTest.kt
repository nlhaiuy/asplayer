package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.core.OnlineKinds
import com.nlhaiuy.asplayer.ui.DetailTitles
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 防回退（v2.0.854 点作品卡片进详情闪退）：
 * 资源 id 不是编译期常量，`const val X = R.string.y` 会把编译期 R 类里的
 * 占位值 0 内联进调用点，运行时 getString(0) 抛 NotFoundException。
 * 资源 id 只能运行时读 R 字段；「无文案」用 null 表达，不用 0 哨兵。
 */
class ResourceIdTest {

    @Test fun detailTitleResourceIdsAreReal() {
        assertEquals(R.string.kind_tag, DetailTitles.TAG_RES)
        assertEquals(R.string.detail_components_illust_1, DetailTitles.ILLUST_RES)
        assertTrue(DetailTitles.TAG_RES != 0)
        assertTrue(DetailTitles.ILLUST_RES != 0)
    }

    @Test fun unknownKindHasNoLabelResource() {
        assertNull(OnlineKinds.labelRes("unknown"))
        assertNull(OnlineKinds.labelRes(""))
        listOf("tag", "va", "circle", "kw", "code").forEach { kind ->
            val res = OnlineKinds.labelRes(kind)
            assertNotNull(kind, res)
            assertTrue(kind, res != 0)
        }
    }

    @Test fun noConstValResourceIdsInMainSource() {
        val root = File("src/main/java/com/nlhaiuy/asplayer")
        val pattern = Regex("""const\s+val\s+\w+\s*(?::\s*Int\s*)?=\s*(?:[\w.]+\.)?R\.(string|drawable|color|dimen|id)\.""")
        val offenders = mutableListOf<String>()
        root.walkTopDown().filter { it.extension == "kt" }.forEach { file ->
            file.readLines().forEachIndexed { index, line ->
                if (pattern.containsMatchIn(line)) {
                    offenders += "${file.relativeTo(root).path}:${index + 1}: ${line.trim()}"
                }
            }
        }
        assertEquals(emptyList<String>(), offenders)
    }
}
