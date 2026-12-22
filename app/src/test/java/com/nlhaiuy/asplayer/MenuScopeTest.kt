package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.ui.AppMenuScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 菜单条目收集：顺序/条件项/单选与动作区分，供 itemShape(index, count) 算形状。 */
class MenuScopeTest {
    @Test fun collectsInOrderWithKinds() {
        val scope = AppMenuScope().apply {
            AppMenuItem("想听", {}, checked = true)
            AppMenuItem("清除进度", {}, checked = false)
            AppMenuItem("全站搜索", {})
            AppMenuItem("从队列移除", {}, enabled = false)
        }
        assertEquals(4, scope.entries.size)
        assertEquals(listOf("想听", "清除进度", "全站搜索", "从队列移除"), scope.entries.map { it.text })
        assertTrue(scope.entries[0].checked == true)
        assertTrue(scope.entries[1].checked == false)
        assertNull(scope.entries[2].checked)
        assertNull(scope.entries[2].icon)
        assertTrue(scope.entries[2].enabled)
        assertFalse(scope.entries[3].enabled)
    }

    @Test fun conditionalItemsChangeCount() {
        fun build(showClear: Boolean) = AppMenuScope().apply {
            AppMenuItem("标记", {}, checked = true)
            if (showClear) AppMenuItem("清除进度", {}, checked = false)
        }.entries.size
        assertEquals(1, build(false))
        assertEquals(2, build(true))
    }
}
