package com.nlhaiuy.asplayer

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Room 3 现行迁移链只有 1→2（成员列表四表，schema 入库校验见
 * RoomSchemaMigrationTest）。这里守住旧 Room 2.x 时期的迁移对象
 * 不被误加回来；升级缺迁移不静默整库重建（审计 5），
 * 新增版本必须带迁移 + schema 更新一起提交。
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
        // 现行 1→2 迁移必须存在
        val current = runCatching {
            Class.forName("com.nlhaiuy.asplayer.data.OnlineCacheKt").getDeclaredField("MIGRATION_1_2")
        }.isSuccess
        assertTrue("MIGRATION_1_2 应存在", current)
    }
}
