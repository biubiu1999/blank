package com.example.novelreader

/** 一本书（书架条目） */
data class Book(
    val id: Long = 0,
    val name: String,
    val path: String,
    val addedAt: Long = System.currentTimeMillis(),
    val progress: Float = 0f,
    val lastPos: Int = 0,
)

/** 章节目录项 */
data class Chapter(val title: String, val start: Int)

/** 书签 */
data class Bookmark(val id: Long, val bookId: Long, val pos: Int, val title: String)

/** 分页结果：每页文本 + 每页首字在全文中的位置 */
data class Paginated(val pages: List<String>, val starts: List<Int>)
