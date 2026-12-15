package com.example.novelreader

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.security.MessageDigest

/**
 * 书籍内容两级缓存：
 * 1. 内存 LRU（默认 2 本）：进程存活期内进出阅读器直接命中，免解码免章节扫描；
 * 2. 磁盘缓存（cache/bookcache 目录）：解码后的纯文本 + 章节目录，冷启动
 *    直接读缓存（约 200ms），跳过「读盘 + 编码探测 + 全文正则扫章节」。
 * 失效策略：按文件 size + lastModified 校验（导入副本不可变，正常恒命中）；
 * 删除书时调用 invalidate 同步清理内存与磁盘。
 */
object BookCache {
    private const val MAX_MEM_BOOKS = 2

    /** 超过该字符数的文本不进内存缓存（低端机内存保护），只做磁盘缓存 */
    private const val MAX_MEM_CHARS = 15000000

    class Entry(val text: String, val chapters: List<Chapter>)

    @Volatile
    private var baseDir: File? = null

    /** 在 Activity onCreate 里初始化，幂等 */
    fun init(appCacheDir: File) {
        baseDir = File(appCacheDir, "bookcache").apply { mkdirs() }
    }

    // ---------- 内存 LRU ----------
    private val mem = LinkedHashMap<String, Entry>()

    @Synchronized
    fun getMem(path: String, size: Long, mtime: Long): Entry? {
        val e = mem.remove(stamp(path, size, mtime)) ?: return null
        mem[stamp(path, size, mtime)] = e // 移到末尾 = 最近使用
        return e
    }

    @Synchronized
    fun putMem(path: String, size: Long, mtime: Long, entry: Entry) {
        if (entry.text.length > MAX_MEM_CHARS) return // 大书只留磁盘
        mem[stamp(path, size, mtime)] = entry
        while (mem.size > MAX_MEM_BOOKS) {
            mem.remove(mem.keys.first())
        }
    }

    @Synchronized
    fun invalidate(path: String) {
        val prefix = path + "|"
        mem.keys.removeAll { it.startsWith(prefix) }
        diskFile(path).delete()
    }

    private fun stamp(path: String, size: Long, mtime: Long) = path + "|" + size + "|" + mtime

    // ---------- 磁盘 ----------
    private fun diskFile(path: String): File {
        val digest = MessageDigest.getInstance("MD5").digest(path.toByteArray())
        val name = digest.joinToString("") { "%02x".format(it) }
        return File(baseDir, name + ".cache")
    }

    /** 读磁盘缓存；size/mtime 不匹配或损坏则删除并返回 null */
    fun loadDisk(path: String, size: Long, mtime: Long): Entry? {
        if (baseDir == null) return null
        val f = diskFile(path)
        if (!f.exists()) return null
        return try {
            DataInputStream(f.inputStream().buffered()).use { din ->
                val s = din.readLong()
                val m = din.readLong()
                if (s != size || m != mtime) {
                    f.delete()
                    return null
                }
                val textLen = din.readInt()
                val textBytes = ByteArray(textLen)
                din.readFully(textBytes)
                val text = String(textBytes, Charsets.UTF_8)
                val n = din.readInt()
                val chapters = ArrayList<Chapter>(n)
                repeat(n) {
                    val tl = din.readInt()
                    val tb = ByteArray(tl)
                    din.readFully(tb)
                    val start = din.readInt()
                    chapters.add(Chapter(String(tb, Charsets.UTF_8), start))
                }
                Entry(text, chapters)
            }
        } catch (_: Throwable) {
            f.delete()
            null
        }
    }

    /** 写磁盘缓存；失败静默（缓存非关键路径） */
    fun saveDisk(path: String, size: Long, mtime: Long, text: String, chapters: List<Chapter>) {
        val dir = baseDir ?: return
        val f = diskFile(path)
        try {
            DataOutputStream(f.outputStream().buffered()).use { dout ->
                dout.writeLong(size)
                dout.writeLong(mtime)
                val tb = text.toByteArray(Charsets.UTF_8)
                dout.writeInt(tb.size)
                dout.write(tb)
                dout.writeInt(chapters.size)
                chapters.forEach { ch ->
                    val titleBytes = ch.title.toByteArray(Charsets.UTF_8)
                    dout.writeInt(titleBytes.size)
                    dout.write(titleBytes)
                    dout.writeInt(ch.start)
                }
            }
        } catch (_: Throwable) {
            f.delete()
        }
    }
}
