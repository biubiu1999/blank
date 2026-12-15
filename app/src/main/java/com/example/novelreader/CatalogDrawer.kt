package com.example.novelreader

import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

/**
 * 左侧抽屉列表 adapter。
 * mode = 0：章节目录（当前章节加粗 + 高亮底色）；
 * mode = 1：书签（显示位置百分比，长按删除）。
 */
class DrawerAdapter(
    private var mode: Int,
    private var chapters: List<Chapter>,
    private var bookmarks: List<Bookmark>,
    private var theme: Settings.Theme,
    private var currentChapter: Int,
    private var totalLength: Int,
    private val onClick: (Int) -> Unit,
    private val onLongClick: (Int) -> Unit,
) : RecyclerView.Adapter<DrawerAdapter.VH>() {

    fun update(
        mode: Int,
        chapters: List<Chapter>,
        bookmarks: List<Bookmark>,
        theme: Settings.Theme,
        currentChapter: Int,
        totalLength: Int,
    ) {
        this.mode = mode
        this.chapters = chapters
        this.bookmarks = bookmarks
        this.theme = theme
        this.currentChapter = currentChapter
        this.totalLength = totalLength
        notifyDataSetChanged()
    }

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val text: TextView = v.findViewById(R.id.itemText)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val v = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_drawer, parent, false)
        return VH(v)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val t = theme
        val sub = (0x99 shl 24) or (t.text and 0x00FFFFFF)
        if (mode == 0) {
            val ch = chapters[position]
            val isCurrent = position == currentChapter
            holder.text.text = ch.title
            holder.text.setTextColor(if (isCurrent) t.text else sub)
            holder.text.setTypeface(null, if (isCurrent) Typeface.BOLD else Typeface.NORMAL)
            holder.text.textSize = if (isCurrent) 15f else 14f
            holder.text.background = if (isCurrent) {
                GradientDrawable().apply { setColor((0x15 shl 24) or (t.text and 0x00FFFFFF)) }
            } else {
                null
            }
            holder.itemView.setOnClickListener { onClick(position) }
            holder.itemView.setOnLongClickListener(null)
        } else {
            val bm = bookmarks[position]
            val denom = totalLength.coerceAtLeast(1)
            val pct = (bm.pos.toFloat() / denom).coerceIn(0f, 1f) * 100
            holder.text.text = "${bm.title}  ·  %.1f%%".format(pct)
            holder.text.setTextColor(t.text)
            holder.text.setTypeface(null, Typeface.NORMAL)
            holder.text.textSize = 14f
            holder.text.background = null
            holder.itemView.setOnClickListener { onClick(position) }
            holder.itemView.setOnLongClickListener {
                onLongClick(position)
                true
            }
        }
    }

    override fun getItemCount(): Int = if (mode == 0) chapters.size else bookmarks.size
}
