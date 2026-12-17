package com.example.migratable.emailrelay

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.example.migratable.R
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 本地任务列表适配器：点击进详情 */
class RelayTaskAdapter(
    private val onClick: (RelayTaskItem) -> Unit
) : RecyclerView.Adapter<RelayTaskAdapter.VH>() {

    private val items = mutableListOf<RelayTaskItem>()

    fun submit(list: List<RelayTaskItem>) {
        items.clear()
        items.addAll(list.sortedByDescending { it.createdAt })
        notifyDataSetChanged()
    }

    class VH(view: View) : RecyclerView.ViewHolder(view) {
        val icon: TextView = view.findViewById(R.id.text_status_icon)
        val title: TextView = view.findViewById(R.id.text_task_title)
        val meta: TextView = view.findViewById(R.id.text_task_meta)
        val status: TextView = view.findViewById(R.id.text_task_status)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val v = LayoutInflater.from(parent.context)
            .inflate(R.layout.row_relay_task, parent, false)
        return VH(v)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val t = items[position]
        holder.icon.text = statusIcon(t.status, t.placeholder)
        holder.title.text = t.title.ifBlank { "未命名任务" }

        val parts = mutableListOf<String>()
        if (t.project.isNotBlank()) parts.add(t.project)
        if (t.branch.isNotBlank()) parts.add(t.branch)
        if (t.createdAt > 0) {
            parts.add(SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(t.createdAt)))
        }
        holder.meta.text = parts.joinToString(" · ").ifBlank { t.id }

        holder.status.text = if (t.placeholder && t.status == "pending") {
            "待回执"
        } else {
            statusLabel(t.status)
        }
        holder.status.setTextColor(statusColor(t.status, t.placeholder))
        holder.itemView.setOnClickListener { onClick(t) }
    }

    override fun getItemCount() = items.size

    private fun statusIcon(status: String, placeholder: Boolean): String = when {
        placeholder && status == "pending" -> "📤"
        else -> when (status.lowercase()) {
            "running" -> "⚙️"
            "done" -> "✅"
            "failed" -> "❌"
            "canceled", "cancelled" -> "🚫"
            "pending" -> "⏳"
            else -> "📋"
        }
    }

    private fun statusColor(status: String, placeholder: Boolean): Int = when {
        placeholder && status == "pending" -> 0xFF999999.toInt()
        else -> when (status.lowercase()) {
            "done" -> 0xFF2E7D32.toInt()
            "failed" -> 0xFFC62828.toInt()
            "running" -> 0xFF1565C0.toInt()
            else -> 0xFF666666.toInt()
        }
    }
}
