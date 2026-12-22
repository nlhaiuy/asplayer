package com.nlhaiuy.asplayer

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Room 3 全新建库：林原确认无旧数据要保留，schema version 从 1 起步、不带旧迁移链。
 * 这里守住「迁移对象已删除」，防止旧链被误加回来。
 */
class Room3MigrationTest {
    @Test
    fun noLegacyMigrationsRemain() {
        val names = listOf("MIGRATION_2_3", "MIGRATION_3_4", "MIGRATION_4_5")
        for (name in names) {
            val exists = runCatching {
                Class.forName("com.nlhaiuy.asplayer.data.OnlineCacheKt").getDeclaredField(name)
            }.isSuccess
            assertTrue("$name 应已删除", !exists)
        }
    }
}
