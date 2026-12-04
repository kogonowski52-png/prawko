package pl.prawko.app.data

import android.database.sqlite.SQLiteDatabase
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.json.JSONObject

internal fun createDatabaseFromSchema(file: File, version: Int, populate: (SQLiteDatabase) -> Unit) {
    val schema = InstrumentationRegistry.getInstrumentation().context.assets
        .open("pl.prawko.app.data.local.PrawkoDatabase/$version.json")
        .bufferedReader()
        .use { JSONObject(it.readText()).getJSONObject("database") }
    file.parentFile?.mkdirs()
    SQLiteDatabase.openOrCreateDatabase(file, null).use { database ->
        val tables = schema.getJSONArray("entities")
        repeat(tables.length()) { offset ->
            val table = tables.getJSONObject(offset)
            val name = table.getString("tableName")
            database.execSQL(table.getString("createSql").replace("\${TABLE_NAME}", name))
            table.optJSONArray("indices")?.let { indices ->
                repeat(indices.length()) { index ->
                    database.execSQL(indices.getJSONObject(index).getString("createSql").replace("\${TABLE_NAME}", name))
                }
            }
        }
        val setup = schema.getJSONArray("setupQueries")
        repeat(setup.length()) { database.execSQL(setup.getString(it)) }
        populate(database)
        database.version = version
    }
}
