package com.nlhaiuy.asplayer

import androidx.sqlite.async.executeSQL
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.nlhaiuy.asplayer.data.MIGRATION_1_2
import java.io.File
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Room schema 入库 + 1→2 迁移开库校验（审计 6）。
 * schema JSON 由 CI 的 KSP 生成后取回入库（app/schemas/），
 * 本测试以它为真源：先按 v2 schema 里非成员表建 v1 库，
 * 跑 MIGRATION_1_2，再断言 sqlite_master 里的表/索引 SQL
 * 与 schema 的 createSql 全集一致——identity hash 对应的
 * 结构在迁移后真实成立，不等真机打开才爆。
 * identity hash 本身的运行时校验（room_master_table 比对）
 * 需要 Room 在设备上开库，属 instrumentation 残余。
 */
class RoomSchemaMigrationTest {

    private fun schemaFile(): File {
        val candidates = listOf(
            File("schemas/com.nlhaiuy.asplayer.data.OnlineDb/2.json"),
            File("app/schemas/com.nlhaiuy.asplayer.data.OnlineDb/2.json"),
        )
        return candidates.firstOrNull { it.isFile }
            ?: error("Room schema 未入库：${candidates.map { it.path }}（CI artifact asplayer-room-schemas 取回）")
    }

    private fun normalize(sql: String): String =
        // sqlite_master 存的 SQL 不带 IF NOT EXISTS，schema 的 createSql 带
        sql.replace("`", "").replace("IF NOT EXISTS ", "")
            .replace(Regex("\\s+"), " ").trim().removeSuffix(";")

    @Test
    fun migration1To2ProducesSchemaStructure() = runBlocking {
        val root = Json.parseToJsonElement(schemaFile().readText()).jsonObject
        val database = root["database"]!!.jsonObject
        assertEquals(2, database["version"]!!.jsonPrimitive.content.toInt())
        val identityHash = database["identityHash"]!!.jsonPrimitive.content
        assertTrue("identityHash 应为 32 位十六进制", identityHash.matches(Regex("[0-9a-f]{32}")))

        val entities = database["entities"]!!.jsonArray.map { it.jsonObject }
        val memberTables = setOf("member_work", "member_relation", "member_state", "member_pending")
        fun createSqls(entity: JsonObject): List<String> {
            // schema 里的 ${'$'}{TABLE_NAME} 占位符换成真实表名才是可执行 SQL
            val table = entity["tableName"]!!.jsonPrimitive.content
            fun real(sql: String) = sql.replace("\${TABLE_NAME}", table)
            return buildList {
                add(real(entity["createSql"]!!.jsonPrimitive.content))
                entity["indices"]?.jsonArray?.forEach {
                    add(real(it.jsonObject["createSql"]!!.jsonPrimitive.content))
                }
            }
        }
        val v1Sql = entities
            .filter { it["tableName"]!!.jsonPrimitive.content !in memberTables }
            .flatMap { createSqls(it) }
        val expected = entities.flatMap { createSqls(it) }.map { normalize(it) }.toSet()

        val connection = BundledSQLiteDriver().open(":memory:")
        try {
            // v1 库：v2 schema 去掉成员四表（1→2 只新增这四表，见 MIGRATION_1_2）
            v1Sql.forEach { connection.executeSQL(it) }
            // 已有数据在迁移后保留
            connection.executeSQL(
                "INSERT INTO work (queryKey, workId, pos, json) VALUES ('q', 1, 0, '{}')",
            )
            MIGRATION_1_2.migrate(connection)

            val actual = mutableSetOf<String>()
            connection.prepare(
                "SELECT sql FROM sqlite_master WHERE sql IS NOT NULL AND name NOT LIKE 'sqlite_%'",
            ).use { statement ->
                while (statement.step()) {
                    statement.getText(0)?.let { actual += normalize(it) }
                }
            }
            assertEquals("迁移后结构应与入库 schema 一致", expected, actual)

            connection.prepare("SELECT COUNT(*) FROM work").use { statement ->
                assertTrue(statement.step())
                assertEquals(1L, statement.getLong(0))
            }
            // 成员四表可写（关系/操作引用完整性靠应用层，表本身先通）
            connection.executeSQL(
                "INSERT INTO member_work (scope, workId, json) VALUES ('s', 1, '{}')",
            )
        } finally {
            connection.close()
        }
    }
}
