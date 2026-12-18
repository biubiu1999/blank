package com.example.novelreader

import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.floatingactionbutton.FloatingActionButton
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {
    private lateinit var db: DbHelper
    private lateinit var settings: Settings
    private lateinit var recycler: RecyclerView
    private lateinit var emptyView: TextView
    private lateinit var loading: ProgressBar
    private val adapter = BookAdapter()
    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var books = listOf<Book>()

    companion object {
        private const val REQ_IMPORT = 1001
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        // 边到边 + 手动吃 inset：Android 15 起系统强制边到边，否则标题栏会被状态栏压住
        WindowCompat.setDecorFitsSystemWindows(window, false)
        // 查书、导书期间不自动息屏
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        settings = Settings(this)
        setupInsets()
        db = DbHelper(this)
        BookCache.init(cacheDir)
        recycler = findViewById(R.id.recycler)
        emptyView = findViewById(R.id.emptyView)
        loading = findViewById(R.id.progressBar)

        recycler.layoutManager = LinearLayoutManager(this)
        recycler.adapter = adapter
        adapter.onClick = { book -> openReader(book) }
        adapter.onLongClick = { book -> confirmDelete(book) }

        findViewById<FloatingActionButton>(R.id.fabImport).setOnClickListener { pickFile() }
        refreshBooks()
    }

    /** 顶部让出状态栏/挖孔，底部让出导航栏 */
    private fun setupInsets() {
        val type = WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
        val root = findViewById<View>(R.id.root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val b = insets.getInsets(type)
            v.setPadding(b.left, b.top, b.right, b.bottom)
            insets
        }
        // 顶栏是全蓝底，图标用浅色
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.isAppearanceLightStatusBars = false
        controller.isAppearanceLightNavigationBars = false
    }

    /** 与阅读页一致的亮度档位（书架是浅色界面，不叠加极暗遮罩） */
    private fun applyBrightness() {
        if (!::settings.isInitialized) return
        val lp = window.attributes
        lp.screenBrightness = settings.windowBrightness(settings.brightnessPct())
        window.attributes = lp
    }

    override fun onResume() {
        super.onResume()
        applyBrightness()
    }

    private fun refreshBooks() {
        books = db.allBooks()
        adapter.submit(books)
        emptyView.visibility = if (books.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun pickFile() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "text/plain"
            // 支持一次选中多个 txt
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            // 部分文件管理器把 txt 标为 octet-stream / 通配 text，一并放行
            putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("text/plain", "text/*", "application/octet-stream"))
        }
        startActivityForResult(intent, REQ_IMPORT)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_IMPORT || resultCode != RESULT_OK) return

        // 多选在 clipData，单选在 data；统一收集后批量导入
        val uris = mutableListOf<Uri>()
        data?.clipData?.let { clip ->
            for (i in 0 until clip.itemCount) uris.add(clip.getItemAt(i).uri)
        }
        if (uris.isEmpty()) data?.data?.let { uris.add(it) }
        if (uris.isEmpty()) return

        loading.visibility = View.VISIBLE
        executor.execute {
            var ok = 0
            var fail = 0
            val booksDir = File(filesDir, "books").apply { mkdirs() }
            for ((i, uri) in uris.withIndex()) {
                try {
                    val displayName = getDisplayName(uri) ?: "未命名"
                    val name = displayName.substringBeforeLast('.', displayName)
                    // 时间戳 + 序号保证批量导入时文件名唯一
                    val dest = File(booksDir, "${System.currentTimeMillis()}_$i.txt")
                    copyStream(uri, dest)
                    db.insertBook(name, dest.absolutePath)
                    ok++
                } catch (t: Throwable) {
                    fail++
                }
            }
            mainHandler.post {
                loading.visibility = View.GONE
                refreshBooks()
                val msg = if (fail == 0) "已导入 $ok 本" else "已导入 $ok 本，失败 $fail 本"
                Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
            }
        }
    }

    /** 从 URI 流式复制（后台线程），全程不阻塞主线程 */
    private fun copyStream(uri: Uri, dest: File) {
        contentResolver.openInputStream(uri).use { input ->
            FileOutputStream(dest).use { output ->
                requireNotNull(input) { "无法读取该文件" }
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    output.write(buf, 0, n)
                }
                output.flush()
            }
        }
    }

    private fun getDisplayName(uri: Uri): String? {
        val cursor = contentResolver.query(uri, null, null, null, null)
        cursor?.use {
            val idx = it.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && it.moveToFirst()) return it.getString(idx)
        }
        return uri.lastPathSegment
    }

    private fun confirmDelete(book: Book) {
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.delete))
            .setMessage(getString(R.string.delete_confirm))
            .setNegativeButton(getString(R.string.cancel), null)
            .setPositiveButton(getString(R.string.delete)) { _, _ ->
                db.deleteBook(book.id)
                File(book.path).delete()
                BookCache.invalidate(book.path) // 同步清理两级缓存
                refreshBooks()
            }
            .show()
    }

    private fun openReader(book: Book) {
        val intent = Intent(this, ReaderActivity::class.java).apply {
            putExtra("book_id", book.id)
            putExtra("book_name", book.name)
            putExtra("book_path", book.path)
            putExtra("last_pos", book.lastPos)
        }
        startActivity(intent)
    }

    override fun onDestroy() {
        super.onDestroy()
        executor.shutdownNow()
    }
}

class BookAdapter : RecyclerView.Adapter<BookAdapter.VH>() {
    private var items = listOf<Book>()
    var onClick: ((Book) -> Unit)? = null
    var onLongClick: ((Book) -> Unit)? = null

    fun submit(list: List<Book>) {
        items = list
        notifyDataSetChanged()
    }

    class VH(view: View) : RecyclerView.ViewHolder(view) {
        val name: TextView = view.findViewById(R.id.bookName)
        val path: TextView = view.findViewById(R.id.bookPath)
        val bar: ProgressBar = view.findViewById(R.id.progressBar)
        val pct: TextView = view.findViewById(R.id.progressText)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_book, parent, false)
        return VH(v)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val b = items[position]
        holder.name.text = b.name
        holder.path.text = "TXT · ${(b.progress * 100).toInt()}%"
        val p = (b.progress * 100).toInt()
        holder.bar.progress = p
        holder.pct.text = "$p%"
        holder.itemView.setOnClickListener { onClick?.invoke(b) }
        holder.itemView.setOnLongClickListener {
            onLongClick?.invoke(b)
            true
        }
    }

    override fun getItemCount(): Int = items.size
}
