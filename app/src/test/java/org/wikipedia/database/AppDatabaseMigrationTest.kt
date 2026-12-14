package org.wikipedia.database

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class AppDatabaseMigrationTest {

    @Test
    fun migratesAutoTranslateSchemaVersion34() {
        assertMigrationKeepsData(File("src/test/resources/database/autotranslate_34.json"))
    }

    @Test
    fun migratesUpstreamSchemaVersion35() {
        assertMigrationKeepsData(File("schemas/org.wikipedia.database.AppDatabase/35.json"))
    }

    @Test
    fun migratesUpstreamSchemaVersion34() {
        assertMigrationKeepsData(File("schemas/org.wikipedia.database.AppDatabase/34.json"))
    }

    private fun assertMigrationKeepsData(schemaFile: File) {
        val database = Json.parseToJsonElement(schemaFile.readText()).jsonObject["database"]!!.jsonObject
        val dbFile = File.createTempFile("migration", ".db").apply { delete() }
        val tablesToFill = listOf("HistoryEntry", "ReadingList", "ReadingListPage", "PageImage")

        SQLiteDatabase.openOrCreateDatabase(dbFile, null).use { db ->
            database["entities"]!!.jsonArray.map { it.jsonObject }.forEach { entity ->
                val tableName = entity["tableName"]!!.jsonPrimitive.content
                db.execSQL(entity["createSql"]!!.jsonPrimitive.content.replace("\${TABLE_NAME}", tableName))
                entity["indices"]?.jsonArray?.forEach { index ->
                    db.execSQL(index.jsonObject["createSql"]!!.jsonPrimitive.content.replace("\${TABLE_NAME}", tableName))
                }
                if (tableName in tablesToFill) {
                    db.insertOrThrow(tableName, null, sampleRow(entity))
                }
            }
            database["setupQueries"]!!.jsonArray.forEach { db.execSQL(it.jsonPrimitive.content) }
            db.version = database["version"]!!.jsonPrimitive.int
        }

        val migrated = Room.databaseBuilder(RuntimeEnvironment.getApplication(), AppDatabase::class.java, dbFile.absolutePath)
            .addMigrations(*AppDatabase.ALL_MIGRATIONS)
            .fallbackToDestructiveMigration(false)
            .allowMainThreadQueries()
            .build()
        try {
            val db = migrated.openHelper.writableDatabase
            assertEquals(DATABASE_VERSION, db.version)
            tablesToFill.forEach { table ->
                db.query("SELECT COUNT(*) FROM `$table`").use {
                    it.moveToFirst()
                    assertEquals("rows in $table", 1, it.getInt(0))
                }
            }
            db.query("SELECT COUNT(*) FROM TranslationCacheEntry").use { it.moveToFirst() }
        } finally {
            migrated.close()
            dbFile.delete()
        }
    }

    private fun sampleRow(entity: JsonObject): ContentValues {
        val values = ContentValues()
        entity["fields"]!!.jsonArray.map { it.jsonObject }.forEach { field ->
            val column = field["columnName"]!!.jsonPrimitive.content
            if (column == "id" || field["notNull"]?.jsonPrimitive?.boolean != true) return@forEach
            when (field["affinity"]!!.jsonPrimitive.content) {
                "INTEGER" -> values.put(column, 1L)
                "REAL" -> values.put(column, 1.0)
                else -> values.put(column, "x")
            }
        }
        return values
    }
}
