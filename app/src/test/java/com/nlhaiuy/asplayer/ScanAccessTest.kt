package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.data.ScanProblem
import com.nlhaiuy.asplayer.data.scanWarningMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 扫描弹窗只针对读不了文件夹，并区分没权限与路径不存在；能读但没有音频不弹。 */
class ScanAccessTest {
    @Test
    fun noPermissionWarns() {
        assertEquals(
            "没有文件夹访问权限，请重新授权后重新扫描",
            scanWarningMessage(setOf(ScanProblem.NO_PERMISSION), trackCount = 0),
        )
    }

    @Test
    fun notFoundWarns() {
        assertEquals(
            "文件夹不存在，可能已被删除或改名，请重新选择文件夹",
            scanWarningMessage(setOf(ScanProblem.NOT_FOUND), trackCount = 0),
        )
    }

    @Test
    fun bothProblemsWarnTogether() {
        assertEquals(
            "有的文件夹没有访问权限，有的已经不存在，请重新授权或重新选择文件夹",
            scanWarningMessage(setOf(ScanProblem.NO_PERMISSION, ScanProblem.NOT_FOUND), trackCount = 0),
        )
    }

    @Test
    fun readableEmptyDoesNotWarn() {
        assertNull(scanWarningMessage(emptySet(), trackCount = 0))
    }

    @Test
    fun problemWithKeptTracksDoesNotWarn() {
        assertNull(scanWarningMessage(setOf(ScanProblem.NO_PERMISSION), trackCount = 3))
    }
}
