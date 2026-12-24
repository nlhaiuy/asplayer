package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.data.ScanProblem
import com.nlhaiuy.asplayer.data.scanWarningMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 扫描弹窗只针对读不了文件夹，带文件夹名并区分没权限与路径不存在；能读但没有音频不弹。 */
class ScanAccessTest {
    @Test
    fun noPermissionWarnsWithName() {
        assertEquals(
            listOf(com.nlhaiuy.asplayer.core.UiText.Res(R.string.scan_no_permission, listOf("音声"))),
            scanWarningMessage(listOf("音声" to ScanProblem.NO_PERMISSION), trackCount = 0),
        )
    }

    @Test
    fun notFoundWarnsWithName() {
        assertEquals(
            listOf(com.nlhaiuy.asplayer.core.UiText.Res(R.string.scan_not_found, listOf("音声"))),
            scanWarningMessage(listOf("音声" to ScanProblem.NOT_FOUND), trackCount = 0),
        )
    }

    @Test
    fun bothProblemsListEachFolder() {
        assertEquals(
            listOf(
                com.nlhaiuy.asplayer.core.UiText.Res(R.string.scan_no_permission, listOf("甲")),
                com.nlhaiuy.asplayer.core.UiText.Res(R.string.scan_not_found, listOf("乙")),
            ),
            scanWarningMessage(
                listOf("甲" to ScanProblem.NO_PERMISSION, "乙" to ScanProblem.NOT_FOUND),
                trackCount = 0,
            ),
        )
    }

    @Test
    fun readableEmptyDoesNotWarn() {
        assertNull(scanWarningMessage(emptyList(), trackCount = 0))
    }

    @Test
    fun problemWithKeptTracksDoesNotWarn() {
        assertNull(scanWarningMessage(listOf("音声" to ScanProblem.NO_PERMISSION), trackCount = 3))
    }
}
