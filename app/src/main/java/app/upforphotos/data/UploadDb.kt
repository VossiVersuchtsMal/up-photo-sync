package app.upforphotos.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import app.upforphotos.net.ErrorKind
import app.upforphotos.sync.Entry
import app.upforphotos.sync.Ledger
import app.upforphotos.sync.MediaItem
import kotlinx.coroutines.flow.MutableStateFlow

class UploadDb(context: Context) : SQLiteOpenHelper(context, "uploads.db", null, 1), Ledger {
    /** Changes with every write, so the screen can refresh. */
    val version = MutableStateFlow(0)

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE uploads(
                path TEXT PRIMARY KEY, size INTEGER NOT NULL, modified INTEGER NOT NULL, done INTEGER NOT NULL,
                sha1 TEXT, remote TEXT, attempts INTEGER NOT NULL DEFAULT 0, error TEXT, at INTEGER NOT NULL)""",
        )
        db.execSQL("CREATE INDEX uploads_sha1 ON uploads(sha1)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    override fun all(): Map<String, Entry> {
        val result = HashMap<String, Entry>()
        readableDatabase.rawQuery("SELECT path, size, modified, done, attempts, error, at FROM uploads", null).use { c ->
            while (c.moveToNext()) {
                val error = c.getString(5)?.let { name -> ErrorKind.entries.find { it.name == name } }
                result[c.getString(0)] =
                    Entry(c.getString(0), c.getLong(1), c.getLong(2), c.getInt(3) == 1, c.getInt(4), error, c.getLong(6))
            }
        }
        return result
    }

    override fun hasContent(sha1: String): Boolean =
        readableDatabase.rawQuery("SELECT 1 FROM uploads WHERE sha1 = ? AND done = 1 LIMIT 1", arrayOf(sha1))
            .use { it.moveToFirst() }

    override fun done(item: MediaItem, sha1: String, remotePath: String?) = write(item) {
        put("done", 1)
        put("sha1", sha1)
        put("remote", remotePath)
    }

    override fun failed(item: MediaItem, error: ErrorKind) {
        val attempts = readableDatabase.rawQuery(
            "SELECT attempts FROM uploads WHERE path = ? AND size = ? AND modified = ?",
            arrayOf(item.path, item.size.toString(), item.modifiedSec.toString()),
        ).use { if (it.moveToFirst()) it.getInt(0) else 0 }
        write(item) {
            put("done", 0)
            put("attempts", attempts + 1)
            put("error", error.name)
        }
    }

    fun forgetFailures() {
        writableDatabase.delete("uploads", "done = 0", null)
        version.value++
    }

    /** Forgets everything, for example after choosing another server. */
    fun clear() {
        writableDatabase.delete("uploads", null, null)
        version.value++
    }

    private fun write(item: MediaItem, fill: ContentValues.() -> Unit) {
        val values = ContentValues().apply {
            put("path", item.path)
            put("size", item.size)
            put("modified", item.modifiedSec)
            put("at", System.currentTimeMillis())
            fill()
        }
        writableDatabase.insertWithOnConflict("uploads", null, values, SQLiteDatabase.CONFLICT_REPLACE)
        version.value++
    }
}
