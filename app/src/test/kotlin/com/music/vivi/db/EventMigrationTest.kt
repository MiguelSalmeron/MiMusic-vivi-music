package com.music.vivi.db

import android.database.Cursor
import androidx.sqlite.db.SupportSQLiteDatabase
import java.io.File
import java.lang.reflect.Proxy
import java.sql.Connection
import java.sql.DriverManager
import java.time.ZoneId
import java.util.TimeZone
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class EventMigrationTest {
    private inline fun <reified T> proxy(crossinline call: (String, Array<out Any?>) -> Any?): T =
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, args ->
            call(method.name, args ?: emptyArray())
        } as T

    private fun adapter(db: Connection): SupportSQLiteDatabase = proxy { name, args ->
        when (name) {
            "execSQL" -> db.prepareStatement(args[0] as String).use { statement ->
                (args.getOrNull(1) as? Array<*>)?.forEachIndexed { index, value ->
                    statement.setObject(index + 1, value)
                }
                statement.execute()
                null
            }
            "query" -> {
                val statement = db.createStatement()
                val rows = statement.executeQuery(args[0] as String)
                proxy<Cursor> { op, params ->
                    when (op) {
                        "moveToNext" -> rows.next()
                        "getLong" -> rows.getLong((params[0] as Int) + 1)
                        "getString" -> rows.getString((params[0] as Int) + 1)
                        "close" -> statement.close()
                        else -> error(op)
                    }
                }
            }
            else -> error(name)
        }
    }

    private fun schema(version: Int, table: String): JsonObject =
        Json.parseToJsonElement(File("schemas/com.music.vivi.db.InternalDatabase/$version.json").readText())
            .jsonObject.getValue("database").jsonObject.getValue("entities").jsonArray
            .single { it.jsonObject["tableName"]?.jsonPrimitive?.content == table }.jsonObject

    private fun migrateCopy(): List<String> = DriverManager.getConnection("jdbc:sqlite::memory:").use { db ->
        val sql = db.createStatement()
        sql.execute("PRAGMA foreign_keys=ON")
        for (name in listOf("song", "event")) {
            val entity = schema(40, name)
            for (item in listOf(entity) + entity.getValue("indices").jsonArray) {
                sql.execute(item.jsonObject.getValue("createSql").jsonPrimitive.content.replace("\${TABLE_NAME}", name))
            }
        }
        sql.execute("INSERT INTO song(id,title,duration,liked,totalPlayTime) VALUES ('abcdefghijk','Test',180,0,0)")
        sql.execute("""INSERT INTO event(id,songId,timestamp,playTime,playlistKey) VALUES
            (1,'abcdefghijk',1767225600000,30000,'local:2'),
            (7,'abcdefghijk',1767225610123,0,NULL),(99,'abcdefghijk',1,1,NULL)""")
        sql.execute("DELETE FROM event WHERE id=99")
        db.autoCommit = false
        MIGRATION_40_41.migrate(adapter(db))
        db.commit()
        assertFalse(sql.executeQuery("PRAGMA foreign_key_check").next())
        val indexes = buildSet {
            sql.executeQuery("PRAGMA index_list(event)").use { while (it.next()) add(it.getString("name")) }
        }
        assertEquals(schema(41,"event").getValue("indices").jsonArray.map {
            it.jsonObject.getValue("name").jsonPrimitive.content
        }.toSet(), indexes)
        val ids = mutableListOf<String>()
        sql.executeQuery("SELECT * FROM event ORDER BY id").use { rows ->
            while (rows.next()) {
                val first = ids.isEmpty()
                assertEquals(if (first) 1 else 7, rows.getInt("id"))
                assertEquals("abcdefghijk", rows.getString("songId"))
                assertEquals(if (first) 30000 else 0, rows.getInt("playTime"))
                assertEquals(if (first) "local:2" else null, rows.getString("playlistKey"))
                val wall = if (first) 1767225600000L else 1767225610123L
                assertEquals(wall, rows.getLong("timestamp"))
                assertEquals(wall + 21600000L, rows.getLong("listened_at_utc_ms"))
                assertEquals(1, rows.getInt("is_legacy"))
                assertEquals("phone", rows.getString("origin_device_label"))
                for (field in listOf("owner_user_id","synced_user_id","origin_device_id","sync_rejected_reason")) {
                    assertNull(rows.getString(field))
                }
                ids += rows.getString("event_uuid")
            }
        }
        assertEquals(2, ids.toSet().size)
        assertEquals("ccc31243-92e0-5f66-b9bd-8aa8f4cbd396", ids.first())
        sql.executeQuery("SELECT seq FROM sqlite_sequence WHERE name='event'").use { assertTrue(it.next()); assertEquals(99, it.getInt(1)) }
        sql.execute("DELETE FROM song")
        assertFalse(sql.executeQuery("SELECT * FROM event").next())
        ids
    }

    @Test fun migrateTwoCopiesOfV40() {
        val previous = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone(ZoneId.of("America/Managua")))
            assertEquals(migrateCopy(), migrateCopy())
        } finally {
            TimeZone.setDefault(previous)
        }
    }
}
