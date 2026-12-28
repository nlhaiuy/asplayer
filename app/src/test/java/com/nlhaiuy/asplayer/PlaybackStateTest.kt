package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.data.LegacyPlaybackState
import com.nlhaiuy.asplayer.data.PlaybackStateStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 冷启动治本：播放状态迁 Room 的纯逻辑——旧 DataStore 转换、
 * 写操作套镜像语义与旧三件套逐项一致（迁移/落盘在真机验）。
 */
class PlaybackStateTest {

    @Test fun legacyConversionKeepsKeysAndFiltersTypes() {
        val legacy = PlaybackStateStore.legacyFrom(
            positions = mapOf("file:a" to 1200L, "file:b" to 34, "file:c" to "坏类型"),
            finished = mapOf("file:a" to true, "file:d" to true),
            played = mapOf("work1" to 999L, "work2" to "坏类型"),
        )
        assertEquals(mapOf("file:a" to 1200L, "file:b" to 34L, "file:c" to 0L), legacy.positions)
        assertEquals(setOf("file:a", "file:d"), legacy.finished)
        assertEquals(mapOf("work1" to 999L, "work2" to 0L), legacy.played)
    }

    @Test fun savePositionClearsFinishedOnlyWhenProgress() {
        var state = PlaybackStateStore.State(finished = setOf("a", "b"), loaded = true)
        state = PlaybackStateStore.apply(state, PlaybackStateStore.Op.SavePosition("a", 5000))
        assertEquals(5000L, state.positions["a"])
        assertEquals(setOf("b"), state.finished)
        // 进度归零（听完清进度）不取消已听标记
        state = PlaybackStateStore.apply(state, PlaybackStateStore.Op.SavePosition("b", 0))
        assertEquals(0L, state.positions["b"])
        assertEquals(setOf("b"), state.finished)
    }

    @Test fun markUnmarkPlayedAndClear() {
        var state = PlaybackStateStore.State(loaded = true)
        state = PlaybackStateStore.apply(state, PlaybackStateStore.Op.MarkFinished("a"))
        state = PlaybackStateStore.apply(state, PlaybackStateStore.Op.MarkPlayed("w1", 123L))
        assertEquals(setOf("a"), state.finished)
        assertEquals(mapOf("w1" to 123L), state.played)
        state = PlaybackStateStore.apply(state, PlaybackStateStore.Op.UnmarkFinished("a"))
        assertTrue(state.finished.isEmpty())
        state = PlaybackStateStore.apply(state, PlaybackStateStore.Op.SavePosition("a", 1))
        state = PlaybackStateStore.apply(state, PlaybackStateStore.Op.ClearAll)
        assertTrue(state.positions.isEmpty() && state.finished.isEmpty() && state.played.isEmpty())
        assertTrue(state.loaded)
    }

    @Test fun pruneStaleOnlyLocalMissing() {
        val state = PlaybackStateStore.State(
            positions = mapOf("file:keep" to 1L, "file:gone" to 2L, "https://x/1" to 3L, "content:gone" to 4L),
            finished = setOf("file:keep", "file:gone", "https://x/1"),
            played = mapOf("w1" to 1L, "wGone" to 2L),
            loaded = true,
        )
        val pruned = PlaybackStateStore.apply(
            state,
            PlaybackStateStore.Op.PruneStale(validUris = setOf("file:keep"), validWorkKeys = setOf("w1")),
        )
        assertEquals(mapOf("file:keep" to 1L, "https://x/1" to 3L), pruned.positions)
        assertEquals(setOf("file:keep", "https://x/1"), pruned.finished)
        assertEquals(mapOf("w1" to 1L), pruned.played)
    }

    @Test fun queuedOpsApplyInOrderOnLoadedState() {
        // 载入前排队的写按提交顺序套到磁盘真值：后写覆盖先写，清历史不复活旧值
        var state = PlaybackStateStore.State(
            positions = mapOf("a" to 100L),
            finished = setOf("a"),
            played = mapOf("w" to 1L),
        )
        val ops = listOf(
            PlaybackStateStore.Op.SavePosition("a", 200),
            PlaybackStateStore.Op.MarkFinished("b"),
            PlaybackStateStore.Op.ClearAll,
            PlaybackStateStore.Op.MarkPlayed("w2", 5L),
        )
        ops.forEach { state = PlaybackStateStore.apply(state, it) }
        assertTrue(state.positions.isEmpty() && state.finished.isEmpty())
        assertEquals(mapOf("w2" to 5L), state.played)
    }

    @Test fun legacyResidualPathsCoverThreeStores() {
        val paths = PlaybackStateStore.legacyResidualPaths()
        assertEquals(12, paths.size)
        for (name in listOf("positions", "finished", "played")) {
            assertTrue("datastore/$name.preferences_pb" in paths)
            assertTrue("shared_prefs/$name.xml" in paths)
        }
        assertTrue(paths.none { it.contains("asplayer") || it.contains("secrets") || it.contains("sync") })
    }

    @Test fun legacyEmptyIsEmpty() {
        assertEquals(LegacyPlaybackState(), PlaybackStateStore.legacyFrom(emptyMap(), emptyMap(), emptyMap()))
    }
}
