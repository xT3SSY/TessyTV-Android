package com.tessytv.android.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

class DatabaseHelper(context: Context) : SQLiteOpenHelper(context, "tessytv_android.db", null, 1) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""
            CREATE TABLE channels (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                title TEXT NOT NULL,
                grp TEXT NOT NULL,
                url TEXT NOT NULL,
                kind TEXT NOT NULL,
                logo TEXT
            )
        """)
        db.execSQL("CREATE INDEX idx_kind_grp ON channels(kind, grp)")
        db.execSQL("CREATE INDEX idx_kind_title ON channels(kind, title)")

        db.execSQL("""
            CREATE TABLE favorites (
                url TEXT PRIMARY KEY,
                title TEXT NOT NULL,
                grp TEXT NOT NULL,
                kind TEXT NOT NULL,
                logo TEXT,
                added_at INTEGER NOT NULL
            )
        """)

        db.execSQL("""
            CREATE TABLE recents (
                url TEXT PRIMARY KEY,
                title TEXT NOT NULL,
                grp TEXT NOT NULL,
                kind TEXT NOT NULL,
                logo TEXT,
                played_at INTEGER NOT NULL
            )
        """)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}

    fun clearChannels() {
        writableDatabase.execSQL("DELETE FROM channels")
    }

    fun insertBatch(items: List<StreamItem>) {
        if (items.isEmpty()) return
        val db = writableDatabase
        db.beginTransaction()
        try {
            val stmt = db.compileStatement("INSERT INTO channels (title, grp, url, kind, logo) VALUES (?, ?, ?, ?, ?)")
            for (it in items) {
                stmt.clearBindings()
                stmt.bindString(1, it.title)
                stmt.bindString(2, it.grp)
                stmt.bindString(3, it.url)
                stmt.bindString(4, it.kind)
                stmt.bindString(5, it.logo)
                stmt.executeInsert()
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun getCount(kind: String): Int {
        readableDatabase.rawQuery("SELECT COUNT(*) FROM channels WHERE kind = ?", arrayOf(kind)).use { c ->
            return if (c.moveToFirst()) c.getInt(0) else 0
        }
    }

    fun getGroups(kind: String): List<String> {
        val list = mutableListOf<String>()
        readableDatabase.rawQuery(
            "SELECT DISTINCT grp FROM channels WHERE kind = ? ORDER BY grp COLLATE NOCASE ASC",
            arrayOf(kind)
        ).use { c ->
            while (c.moveToNext()) list.add(c.getString(0))
        }
        return list
    }

    fun getItemsByGroup(kind: String, grp: String): List<StreamItem> {
        val list = mutableListOf<StreamItem>()
        readableDatabase.rawQuery(
            "SELECT id, title, grp, url, kind, logo FROM channels WHERE kind = ? AND grp = ? ORDER BY title COLLATE NOCASE ASC",
            arrayOf(kind, grp)
        ).use { c ->
            while (c.moveToNext()) {
                list.add(StreamItem(c.getLong(0), c.getString(1), c.getString(2), c.getString(3), c.getString(4), c.getString(5) ?: ""))
            }
        }
        return list
    }

    fun search(kind: String, query: String, limit: Int = 200): List<StreamItem> {
        val list = mutableListOf<StreamItem>()
        val like = "%$query%"
        readableDatabase.rawQuery(
            "SELECT id, title, grp, url, kind, logo FROM channels WHERE kind = ? AND (title LIKE ? OR grp LIKE ?) ORDER BY title COLLATE NOCASE ASC LIMIT ?",
            arrayOf(kind, like, like, limit.toString())
        ).use { c ->
            while (c.moveToNext()) {
                list.add(StreamItem(c.getLong(0), c.getString(1), c.getString(2), c.getString(3), c.getString(4), c.getString(5) ?: ""))
            }
        }
        return list
    }

    fun getRecentlyAdded(limit: Int = 25): List<StreamItem> {
        val unique = LinkedHashMap<String, StreamItem>()
        readableDatabase.rawQuery(
            "SELECT id, title, grp, url, kind, logo FROM channels ORDER BY id DESC LIMIT 400",
            null
        ).use { c ->
            while (c.moveToNext() && unique.size < limit) {
                val item = StreamItem(c.getLong(0), c.getString(1), c.getString(2), c.getString(3), c.getString(4), c.getString(5) ?: "")
                val base = if (item.kind == "Series") StreamClassifier.getBaseTitle(item.title) else item.title
                val key = "${item.kind}::${base.lowercase()}"
                if (!unique.containsKey(key)) {
                    unique[key] = item.copy(title = base)
                }
            }
        }
        return unique.values.toList()
    }

    fun getFavoriteUrls(): Set<String> {
        val set = mutableSetOf<String>()
        readableDatabase.rawQuery("SELECT url FROM favorites", null).use { c ->
            while (c.moveToNext()) set.add(c.getString(0))
        }
        return set
    }

    fun getFavorites(): List<StreamItem> {
        val list = mutableListOf<StreamItem>()
        readableDatabase.rawQuery("SELECT title, grp, url, kind, logo FROM favorites ORDER BY added_at DESC", null).use { c ->
            while (c.moveToNext()) {
                list.add(StreamItem(0, c.getString(0), c.getString(1), c.getString(2), c.getString(3), c.getString(4) ?: ""))
            }
        }
        return list
    }

    fun toggleFavorite(item: StreamItem): Boolean {
        val db = writableDatabase
        val exists = db.rawQuery("SELECT 1 FROM favorites WHERE url = ?", arrayOf(item.url)).use { it.moveToFirst() }
        return if (exists) {
            db.delete("favorites", "url = ?", arrayOf(item.url))
            false
        } else {
            val cv = ContentValues().apply {
                put("url", item.url)
                put("title", item.title)
                put("grp", item.grp)
                put("kind", item.kind)
                put("logo", item.logo)
                put("added_at", System.currentTimeMillis())
            }
            db.insertWithOnConflict("favorites", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
            true
        }
    }

    fun addRecent(item: StreamItem) {
        val cv = ContentValues().apply {
            put("url", item.url)
            put("title", item.title)
            put("grp", item.grp)
            put("kind", item.kind)
            put("logo", item.logo)
            put("played_at", System.currentTimeMillis())
        }
        writableDatabase.insertWithOnConflict("recents", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
        writableDatabase.execSQL("DELETE FROM recents WHERE url NOT IN (SELECT url FROM recents ORDER BY played_at DESC LIMIT 30)")
    }

    fun getRecents(): List<StreamItem> {
        val list = mutableListOf<StreamItem>()
        readableDatabase.rawQuery("SELECT title, grp, url, kind, logo FROM recents ORDER BY played_at DESC", null).use { c ->
            while (c.moveToNext()) {
                list.add(StreamItem(0, c.getString(0), c.getString(1), c.getString(2), c.getString(3), c.getString(4) ?: ""))
            }
        }
        return list
    }
}
