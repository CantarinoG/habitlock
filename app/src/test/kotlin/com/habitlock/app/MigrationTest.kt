package com.habitlock.app

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.habitlock.app.data.AppDatabase
import com.habitlock.core.model.Reminder
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class)
class MigrationTest {
    @Test fun `a version 1 database keeps its habits`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val file = context.getDatabasePath("old.db").also { it.parentFile!!.mkdirs() }
        val schema = Json.parseToJsonElement(File("schemas/com.habitlock.app.data.AppDatabase/1.json").readText()).jsonObject["database"]!!.jsonObject
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            schema["entities"]!!.jsonArray.map { it.jsonObject }.forEach {
                db.execSQL(it["createSql"]!!.jsonPrimitive.content.replace("\${TABLE_NAME}", it["tableName"]!!.jsonPrimitive.content))
            }
            schema["setupQueries"]!!.jsonArray.forEach { db.execSQL(it.jsonPrimitive.content) }
            db.execSQL("INSERT INTO habits VALUES ('h','Get up','','c','s','2026-12-24',375,127,'Manual','','Repeat',375,5,391,1,0,2,1)")
            db.version = 1
        }
        val db = Room.databaseBuilder(context, AppDatabase::class.java, "old.db").addMigrations(*AppDatabase.MIGRATIONS).build()
        val habit = db.dao().habit("h")!!
        assertTrue("still waiting to upload", habit.dirty)
        assertEquals("Get up", habit.title)
        assertEquals(391, habit.failAt)
        assertEquals(setOf(Reminder.Repeat), habit.toModel().reminders)
        assertNull(habit.openApp)
        db.close()
    }
}
