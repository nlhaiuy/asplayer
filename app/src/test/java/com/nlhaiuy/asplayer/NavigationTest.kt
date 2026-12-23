package com.nlhaiuy.asplayer

import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import com.nlhaiuy.asplayer.ui.AllSitesSearchKey
import com.nlhaiuy.asplayer.ui.LibraryKey
import com.nlhaiuy.asplayer.ui.LibrarySearchKey
import com.nlhaiuy.asplayer.ui.Navigator
import com.nlhaiuy.asplayer.ui.OnlinePlaylistKey
import com.nlhaiuy.asplayer.ui.OnlineRootKey
import com.nlhaiuy.asplayer.ui.OnlineSearchKey
import com.nlhaiuy.asplayer.ui.OnlineWorkKey
import com.nlhaiuy.asplayer.ui.SettingsKey
import com.nlhaiuy.asplayer.ui.SettingsSection
import com.nlhaiuy.asplayer.ui.SettingsSectionKey
import com.nlhaiuy.asplayer.ui.SiteKey
import com.nlhaiuy.asplayer.ui.SiteSearchKey
import com.nlhaiuy.asplayer.ui.SiteWorkKey
import com.nlhaiuy.asplayer.ui.WorkKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 六分区模型：本地音声库、ASMRONE、JPASMR、ASMR18、JASMR、EMOE 同级，
 * 各自独立栈；小分区页内切换不进栈；搜索/详情/播放列表下钻压栈；
 * 六分区根部返回不弹根、不回本地（界面不注册拦截，系统直接退出）。
 */
class NavigationTest {
    private fun navigator(initial: String = "local"): Navigator {
        val stacks = mapOf<String, NavBackStack<NavKey>>(
            "local" to NavBackStack(LibraryKey),
            "asmr" to NavBackStack(OnlineRootKey),
            "jp" to NavBackStack(SiteKey("jp")),
            "a18" to NavBackStack(SiteKey("a18")),
        )
        return Navigator(stacks, initial)
    }

    @Test
    fun multiStackKeepsEachStackAndSwitchIsInstant() {
        val nav = navigator()
        nav.showTop("asmr")
        nav.openOnlineWork(42)
        assertEquals("asmr", nav.topLevel)
        assertEquals(OnlineWorkKey(42), nav.top)
        nav.showTop("jp")
        // 同级六分区切换无转场
        assertTrue(nav.instantTransition)
        nav.clearInstantTransition()
        nav.showTop("asmr")
        // 切回 asmr 栈原样保留，不重载
        assertEquals(OnlineWorkKey(42), nav.top)
        assertEquals(2, nav.stack.size)
    }

    @Test
    fun rootBackDoesNotPopOrReturnLocalInAnyPartition() {
        for (partition in listOf("local", "asmr", "jp", "a18")) {
            val nav = navigator(partition)
            assertTrue(nav.atRoot)
            // 根部不弹根：界面不注册拦截，系统返回直接退出，不回本地/默认小分区
            assertNull(nav.popTop())
            assertEquals(partition, nav.topLevel)
            assertEquals(1, nav.stack.size)
        }
        // 访问顺序 local -> jp -> asmr：根部返回也不跳其他分区
        val nav = navigator()
        nav.showTop("jp")
        nav.showTop("asmr")
        assertNull(nav.popTop())
        assertEquals("asmr", nav.topLevel)
    }

    @Test
    fun onlineSearchPushesAndPopsBackToDetail() {
        val nav = navigator()
        nav.showTop("asmr")
        nav.openOnlineWork(7)
        val search = nav.pushOnlineSearch("\$tag:x\$")
        assertEquals(search, nav.top)
        assertEquals(3, nav.stack.size)
        // 详情点标签搜索：返回弹回详情，不回根部列表
        assertEquals(search, nav.popTop())
        assertEquals(OnlineWorkKey(7), nav.top)
    }

    @Test
    fun nestedOnlineSearchesAreIndependent() {
        val nav = navigator()
        nav.showTop("asmr")
        val first = nav.pushOnlineSearch("a")
        nav.openOnlineWork(9)
        val second = nav.pushOnlineSearch("a b")
        assertTrue(first.id != second.id)
        // 叠加搜索基准词取栈里最近一层搜索的当前词
        val base = nav.onlineSearchBase("discover", "root") { id, fallback ->
            if (id == second.id) "a b c" else fallback
        }
        assertEquals("a b c", base)
        assertEquals(second, nav.popTop())
        assertEquals(OnlineWorkKey(9), nav.top)
        assertEquals(OnlineWorkKey(9), nav.popTop())
        assertEquals(first, nav.top)
    }

    @Test
    fun siteSearchPushesAndPopsBackToDetail() {
        val nav = navigator()
        nav.showTop("jp")
        nav.openSiteWork("jp", "post1")
        val search = nav.pushSiteSearch("jp", termPath = "tag/x", termLabel = "x")
        assertEquals(SiteSearchKey("jp", search.id, "", "tag/x", "x"), nav.top)
        // 站点详情点标签：进入搜索下钻页，返回弹回详情
        assertEquals(search, nav.popTop())
        assertEquals(SiteWorkKey("jp", "post1"), nav.top)
        // 手动搜索同样压当前历史栈，不切分区
        val manual = nav.pushSiteSearch("a18", text = "keyword")
        assertEquals("jp", nav.topLevel)
        assertEquals(manual, nav.top)
        assertEquals(manual, nav.popTop())
        assertEquals(SiteWorkKey("jp", "post1"), nav.top)
    }

    @Test
    fun librarySearchPushesAndPopsBackToWork() {
        val nav = navigator()
        nav.openWork("work1")
        // 本地分类页点社团/声优与详情点标签同一机制：压搜索目的地
        nav.openLibrarySearch("circle")
        assertEquals(LibrarySearchKey("circle"), nav.top)
        assertEquals(LibrarySearchKey("circle"), nav.popTop())
        assertEquals(WorkKey("work1"), nav.top)
    }

    @Test
    fun playlistReturnsToAllListsRoot() {
        val nav = navigator()
        nav.showTop("asmr")
        // 全部列表是分区根的列表小分区；进入某个播放列表是下钻入栈
        nav.pushOnlinePlaylist("pl1", "我的列表")
        assertEquals(OnlinePlaylistKey("pl1", "我的列表"), nav.top)
        assertEquals(2, nav.stack.size)
        assertEquals(OnlinePlaylistKey("pl1", "我的列表"), nav.popTop())
        assertEquals(OnlineRootKey, nav.top)
        assertTrue(nav.atRoot)
    }

    @Test
    fun sectionSwitchFromDrillDownPopsToPartitionRoot() {
        val nav = navigator()
        nav.showTop("asmr")
        nav.pushOnlinePlaylist("pl1", "我的列表")
        // 在播放列表里点快捷卡片切小分区：弹回分区根单层，无转场，不留子层级
        nav.popToPartitionRoot("asmr")
        assertEquals(listOf(OnlineRootKey), nav.stack)
        assertTrue(nav.atRoot)
        assertTrue(nav.instantTransition)

        val site = navigator()
        site.showTop("jp")
        site.clearInstantTransition()
        site.pushSiteSearch("jp", text = "x")
        site.popToPartitionRoot("jp")
        assertEquals(listOf(SiteKey("jp")), site.stack)
        assertTrue(site.instantTransition)
    }

    @Test
    fun drillDownPushIsNotInstant() {
        val nav = navigator()
        nav.showTop("asmr")
        nav.clearInstantTransition()
        nav.pushOnlineSearch("x")
        // 搜索下钻保留缩放转场
        assertFalse(nav.instantTransition)
        nav.popTop()
        nav.pushOnlinePlaylist("pl1", "列表")
        assertFalse(nav.instantTransition)
    }

    @Test
    fun crossPartitionSeriesReturnsToOriginDetail() {
        // 本地详情 -> ASMRONE 系列作品：压当前历史栈，返回原详情，不落 ASMRONE 根部
        val nav = navigator()
        nav.openWork("localA")
        nav.openOnlineWork(42)
        assertEquals("local", nav.topLevel)
        assertEquals(OnlineWorkKey(42), nav.top)
        assertEquals(OnlineWorkKey(42), nav.popTop())
        assertEquals(WorkKey("localA"), nav.top)
        assertEquals("local", nav.topLevel)

        // ASMRONE 详情 -> jp 系列作品：返回 ASMRONE 原详情
        val asmr = navigator("asmr")
        asmr.openOnlineWork(7)
        asmr.openSiteWork("jp", "post9")
        assertEquals("asmr", asmr.topLevel)
        assertEquals(SiteWorkKey("jp", "post9"), asmr.popTop())
        assertEquals(OnlineWorkKey(7), asmr.top)
    }

    @Test
    fun continuousCrossPartitionPopsLayerByLayer() {
        // 本地 -> ASMRONE -> jp -> a18：逐层弹回每一层原详情
        val nav = navigator()
        nav.openWork("localA")
        nav.openOnlineWork(42)
        nav.openSiteWork("jp", "post9")
        // 跨分区详情内点标签：搜索压同一历史栈，返回先弹回 jp 详情
        val search = nav.pushSiteSearch("jp", termPath = "tag/x", termLabel = "x")
        assertEquals(search, nav.popTop())
        assertEquals(SiteWorkKey("jp", "post9"), nav.top)
        nav.openSiteWork("a18", "post10")
        assertEquals(SiteWorkKey("a18", "post10"), nav.popTop())
        assertEquals(SiteWorkKey("jp", "post9"), nav.top)
        assertEquals(SiteWorkKey("jp", "post9"), nav.popTop())
        assertEquals(OnlineWorkKey(42), nav.top)
        // 跨分区 ASMRONE 详情内点标签同理
        val tagSearch = nav.pushOnlineSearch("\$tag:y\$")
        assertEquals(tagSearch, nav.popTop())
        assertEquals(OnlineWorkKey(42), nav.top)
        assertEquals(OnlineWorkKey(42), nav.popTop())
        assertEquals(WorkKey("localA"), nav.top)
        assertEquals("local", nav.topLevel)
    }

    @Test
    fun settingsSectionPushesAndPopsBackToSettingsRoot() {
        val nav = navigator()
        nav.openSettings()
        nav.openSettingsSection(SettingsSection.Lyrics.id)
        assertEquals(SettingsSectionKey("lyrics"), nav.top)
        // 二级页返回弹回设置一级页，不是退出设置
        assertEquals(SettingsSectionKey("lyrics"), nav.popTop())
        assertEquals(SettingsKey, nav.top)
        // 再返回才离开设置
        assertEquals(SettingsKey, nav.popTop())
        assertEquals(LibraryKey, nav.top)
    }

    @Test
    fun crashPromptDeepLinksToDiagnosticsSection() {
        val nav = navigator()
        nav.openSettings(SettingsSection.Diagnostics.id)
        // 深链栈形：一级页在下、诊断二级页在上，返回先回一级页
        assertEquals(
            listOf(LibraryKey, SettingsKey, SettingsSectionKey("diagnostics")),
            nav.stack,
        )
        assertEquals(SettingsSectionKey("diagnostics"), nav.popTop())
        assertEquals(SettingsKey, nav.top)
    }

    @Test
    fun leavingSettingsPopsSectionTogether() {
        val nav = navigator()
        nav.openSettings(SettingsSection.Library.id)
        // 从设置二级页打开作品：设置两层一并弹掉，不留孤层
        nav.openWork("work1")
        assertEquals(listOf(LibraryKey, WorkKey("work1")), nav.stack)

        val closed = navigator()
        closed.openSettings(SettingsSection.Diagnostics.id)
        closed.closeSettings()
        assertEquals(listOf(LibraryKey), closed.stack)
    }

    @Test
    fun settingsSectionFromIdRejectsUnknown() {
        assertEquals(SettingsSection.Playback, SettingsSection.fromId("playback"))
        assertEquals(SettingsSection.Lyrics, SettingsSection.fromId("lyrics"))
        assertEquals(SettingsSection.Library, SettingsSection.fromId("library"))
        assertEquals(SettingsSection.Diagnostics, SettingsSection.fromId("diagnostics"))
        assertNull(SettingsSection.fromId("unknown"))
    }

    @Test
    fun searchIdContinuesAfterRestoredStack() {
        // 进程恢复：栈里已有 id=1/7 的搜索，新搜索续排不碰撞（审计 15）
        val stacks = mapOf<String, NavBackStack<NavKey>>(
            "local" to NavBackStack(LibraryKey),
            "asmr" to NavBackStack(OnlineRootKey, OnlineSearchKey(1L, "a")),
            "jp" to NavBackStack(SiteKey("jp"), SiteSearchKey("jp", 7L, "x")),
            "a18" to NavBackStack(SiteKey("a18")),
        )
        val nav = Navigator(stacks, "asmr")
        val online = nav.pushOnlineSearch("b")
        assertEquals(8L, online.id)
        val site = nav.pushSiteSearch("jp", text = "y")
        assertEquals(9L, site.id)
    }

    @Test
    fun sameWorkDetailDoesNotStackTwice() {
        // 同作品详情去重（审计 15，对照 openWork）：旧层移除、新层在顶
        val nav = navigator("asmr")
        nav.openOnlineWork(42)
        nav.openOnlineWork(43)
        nav.openOnlineWork(42)
        assertEquals(
            listOf(OnlineRootKey, OnlineWorkKey(43), OnlineWorkKey(42)),
            nav.stack,
        )
        // 已在栈顶时重复打开不动栈（不重启详情页状态）
        nav.openOnlineWork(42)
        assertEquals(3, nav.stack.size)

        val site = navigator("jp")
        site.openSiteWork("jp", "post1")
        site.openSiteWork("a18", "post2")
        site.openSiteWork("jp", "post1")
        assertEquals(
            listOf(SiteKey("jp"), SiteWorkKey("a18", "post2"), SiteWorkKey("jp", "post1")),
            site.stack,
        )
    }

    @Test
    fun samePlaylistAndAllSitesSearchDoNotStackTwice() {
        val nav = navigator("asmr")
        nav.pushOnlinePlaylist("pl1", "列表一")
        nav.openOnlineWork(1)
        nav.pushOnlinePlaylist("pl1", "列表一改名")
        assertEquals(
            listOf(
                OnlineRootKey,
                OnlineWorkKey(1),
                OnlinePlaylistKey("pl1", "列表一改名"),
            ),
            nav.stack,
        )
        nav.pushAllSitesSearch("RJ1")
        nav.openOnlineWork(2)
        nav.pushAllSitesSearch("RJ1")
        assertEquals(
            listOf(
                OnlineRootKey,
                OnlineWorkKey(1),
                OnlinePlaylistKey("pl1", "列表一改名"),
                OnlineWorkKey(2),
                AllSitesSearchKey("RJ1"),
            ),
            nav.stack,
        )
    }

    @Test
    fun reopenSettingsFromSectionPopsBackToRoot() {
        val nav = navigator()
        nav.openSettings(SettingsSection.Lyrics.id)
        // 已在设置二级页时再开设置：弹回一级，不叠第二层
        nav.openSettings()
        assertEquals(listOf(LibraryKey, SettingsKey), nav.stack)
        nav.openSettings(SettingsSection.Diagnostics.id)
        assertEquals(
            listOf(LibraryKey, SettingsKey, SettingsSectionKey("diagnostics")),
            nav.stack,
        )
    }
}
