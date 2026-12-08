package com.edition.mynative.movemotion

import android.graphics.drawable.GradientDrawable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.edition.mynative.movemotion.databinding.ItemProjectBinding
import java.text.DateFormat
import java.util.Date

class ProjectAdapter(
    private val onOpen: (Project) -> Unit,
    private val onMore: (View, Project) -> Unit
) : ListAdapter<Project, ProjectAdapter.Holder>(Diff) {

    class Holder(val binding: ItemProjectBinding) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder =
        Holder(ItemProjectBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val p = getItem(position)
        val b = holder.binding
        val ctx = b.root.context
        val d = ctx.resources.displayMetrics.density

        b.txtName.text = p.name
        b.txtMeta.text = ctx.getString(R.string.meta_fmt, p.width, p.height, p.fps)
        b.txtDate.text = ctx.getString(
            R.string.modified_fmt,
            DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
                .format(Date(p.updatedAt))
        )

        // miniatura na proporção do projeto, com a cor de fundo escolhida
        val box = 56f * d
        val ratio = p.width.toFloat() / p.height
        val (w, h) = if (ratio >= 1f) box to box / ratio else box * ratio to box
        b.thumb.layoutParams = b.thumb.layoutParams.apply {
            width = w.toInt().coerceAtLeast(1)
            height = h.toInt().coerceAtLeast(1)
        }
        b.thumb.background = GradientDrawable().apply {
            setColor(p.background)
            setStroke((1 * d).toInt(), 0xFF35195C.toInt())
            cornerRadius = 4 * d
        }

        b.root.setOnClickListener { onOpen(p) }
        b.btnMore.setOnClickListener { onMore(it, p) }
    }

    private object Diff : DiffUtil.ItemCallback<Project>() {
        override fun areItemsTheSame(a: Project, b: Project) = a.id == b.id
        override fun areContentsTheSame(a: Project, b: Project) = a == b
    }
}
