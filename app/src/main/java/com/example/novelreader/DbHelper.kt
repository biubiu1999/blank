package com.example.novelreader

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/** 本地数据库：书架 + 书签。纯本地，无联网。 */
class DbHelper(context: Context) :
    SQLiteOpenHelper(context.applicationContext, "novel_reader.db", null, 1) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE books (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT," +
                "name TEXT NOT NULL," +
                "path TEXT NOT NULL," +
                "added_at INTEGER NOT NULL," +
                "progress REAL DEFAULT 0," +
                "last_pos INTEGER DEFAULT 0)"
        )
        db.execSQL(
            "CREATE TABLE bookmarks (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT," +
                "book_id INTEGER NOT NULL," +
                "pos INTEGER NOT NULL," +
                "title TEXT NOT NULL)"
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}

    fun allBooks(): List<Book> {
        val list = mutableListOf<Book>()
        readableDatabase.query("books", null, null, null, null, null, "added_at DESC")
            .use { c ->
                while (c.moveToNext()) {
                    list.add(
                        Book(
                            id = c.getLong(c.getColumnIndexOrThrow("id")),
                            name = c.getString(c.getColumnIndexOrThrow("name")),
                            path = c.getString(c.getColumnIndexOrThrow("path")),
                            addedAt = c.getLong(c.getColumnIndexOrThrow("added_at")),
                            progress = c.getFloat(c.getColumnIndexOrThrow("progress")),
                            lastPos = c.getInt(c.getColumnIndexOrThrow("last_pos")),
                        )
                    )
                }
            }
        return list
    }

    fun insertBook(name: String, path: String): Long {
        val cv = ContentValues().apply {
            put("name", name)
            put("path", path)
            put("added_at", System.currentTimeMillis())
        }
        return writableDatabase.insert("books", null, cv)
    }

    fun updateProgress(id: Long, progress: Float, lastPos: Int) {
        val cv = ContentValues().apply {
            put("progress", progress)
            put("last_pos", lastPos)
        }
        writableDatabase.update("books", cv, "id=?", arrayOf(id.toString()))
    }

    fun deleteBook(id: Long) {
        writableDatabase.delete("books", "id=?", arrayOf(id.toString()))
        writableDatabase.delete("bookmarks", "book_id=?", arrayOf(id.toString()))
    }

    fun bookmarks(bookId: Long): List<Bookmark> {
        val list = mutableListOf<Bookmark>()
        readableDatabase.query(
            "bookmarks", null, "book_id=?", arrayOf(bookId.toString()),
            null, null, "pos ASC"
        ).use { c ->
            while (c.moveToNext()) {
                list.add(
                    Bookmark(
                        id = c.getLong(c.getColumnIndexOrThrow("id")),
                        bookId = c.getLong(c.getColumnIndexOrThrow("book_id")),
                        pos = c.getInt(c.getColumnIndexOrThrow("pos")),
                        title = c.getString(c.getColumnIndexOrThrow("title")),
                    )
                )
            }
        }
        return list
    }

    fun addBookmark(bookId: Long, pos: Int, title: String): Long {
        val cv = ContentValues().apply {
            put("book_id", bookId)
            put("pos", pos)
            put("title", title)
        }
        return writableDatabase.insert("bookmarks", null, cv)
    }

    fun deleteBookmark(id: Long) {
        writableDatabase.delete("bookmarks", "id=?", arrayOf(id.toString()))
    }
}
