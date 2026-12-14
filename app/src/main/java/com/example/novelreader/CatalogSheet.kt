package com.example.novelreader

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.bottomsheet.BottomSheetDialogFragment

/** 目录弹窗 */
class CatalogSheet : BottomSheetDialogFragment() {
    private var chapters = listOf<Chapter>()
    private var onPick: ((Int) -> Unit)? = null

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?,
    ): View {
        val rv = RecyclerView(requireContext()).apply {
            layoutManager = LinearLayoutManager(context)
            adapter = ChapterAdapter(chapters) { pos ->
                onPick?.invoke(pos)
                dismiss()
            }
            setPadding(0, 24, 0, 24)
        }
        return rv
    }

    override fun onStart() {
        super.onStart()
        dialog?.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)
            ?.let { it.layoutParams.height = (resources.displayMetrics.heightPixels * 0.7).toInt() }
    }

    class ChapterAdapter(
        private val items: List<Chapter>,
        private val onClick: (Int) -> Unit,
    ) : RecyclerView.Adapter<ChapterAdapter.VH>() {

        class VH(v: View) : RecyclerView.ViewHolder(v) {
            val title: TextView = v.findViewById(android.R.id.text1)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val v = LayoutInflater.from(parent.context)
                .inflate(android.R.layout.simple_list_item_1, parent, false)
            return VH(v)
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            holder.title.text = items[position].title
            holder.title.textSize = 15f
            holder.itemView.setOnClickListener { onClick(position) }
        }

        override fun getItemCount(): Int = items.size
    }

    companion object {
        fun show(activity: androidx.fragment.app.FragmentActivity, chapters: List<Chapter>, onPick: (Int) -> Unit) {
            CatalogSheet().apply {
                this.chapters = chapters
                this.onPick = onPick
            }.show(activity.supportFragmentManager, "catalog")
        }
    }
}
