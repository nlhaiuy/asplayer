package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.ui.TileAction
import com.nlhaiuy.asplayer.ui.collapsedTitleShown
import com.nlhaiuy.asplayer.ui.tileActionOf
import org.junit.Assert.assertEquals
import org.junit.Test

class PartitionPageTest {
    @Test fun needsAccountButLoggedOutAsksToLogin() {
        assertEquals(TileAction.Login, tileActionOf(needsAccount = true, loggedIn = false, drilled = false))
        // 下钻页也一样：先登录，不弹回分区根
        assertEquals(TileAction.Login, tileActionOf(needsAccount = true, loggedIn = false, drilled = true))
    }

    @Test fun loggedInSelectsAndPopsOnlyWhenDrilled() {
        assertEquals(TileAction.Select, tileActionOf(needsAccount = true, loggedIn = true, drilled = false))
        assertEquals(TileAction.SelectAndPopToRoot, tileActionOf(needsAccount = true, loggedIn = true, drilled = true))
    }

    @Test fun collapsedTitleOnlyAfterHalfCollapsed() {
        assertEquals(false, collapsedTitleShown(0f))
        assertEquals(false, collapsedTitleShown(0.49f))
        assertEquals(true, collapsedTitleShown(0.5f))
        assertEquals(true, collapsedTitleShown(1f))
    }

    @Test fun tilesWithoutAccountRequirementNeverAskToLogin() {
        assertEquals(TileAction.Select, tileActionOf(needsAccount = false, loggedIn = false, drilled = false))
        assertEquals(TileAction.SelectAndPopToRoot, tileActionOf(needsAccount = false, loggedIn = false, drilled = true))
    }
}
