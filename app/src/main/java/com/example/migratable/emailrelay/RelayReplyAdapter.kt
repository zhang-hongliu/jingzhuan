package com.example.migratable.emailrelay

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.example.migratable.R
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 回复列表适配器：按时间倒序展示结构化回复 */
class RelayReplyAdapter(
    private val onUseTaskId: (String) -> Unit
) : RecyclerView.Adapter<RelayReplyAdapter.VH>() {

    private val items = mutableListOf<RelayReply>()

    fun submit(list: List<RelayReply>) {
        items.clear()
        // 时间倒序，无时间的排最后
        items.addAll(list.sortedByDescending { if (it.time > 0) it.time else Long.MIN_VALUE })
        notifyDataSetChanged()
    }

    class VH(view: View) : RecyclerView.ViewHolder(view) {
        val icon: TextView = view.findViewById(R.id.text_icon)
        val type: TextView = view.findViewById(R.id.text_type)
        val time: TextView = view.findViewById(R.id.text_time)
        val title: TextView = view.findViewById(R.id.text_title)
        val detail: TextView = view.findViewById(R.id.text_detail)
        val body: TextView = view.findViewById(R.id.text_text)
        val actionRow: View = view.findViewById(R.id.row_actions)
        val btnUse: Button = view.findViewById(R.id.btn_use_task_id)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val v = LayoutInflater.from(parent.context)
            .inflate(R.layout.row_relay_reply, parent, false)
        return VH(v)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val r = items[position]
        holder.icon.text = typeIcon(r.type)
        holder.type.text = when (r.type) {
            "pong" -> "连通测试 pong"
            "project_list" -> "项目列表"
            "task_list" -> "任务列表"
            "task_created" -> "任务已创建"
            "task_status" -> "任务状态"
            "message_ack" -> "消息已转达"
            "task_ack" -> "指令已受理"
            "error" -> "错误"
            "notice" -> "说明"
            else -> r.type.ifBlank { "回复" }
        }
        holder.time.text = if (r.time > 0) formatTime(r.time) else ""

        val task = r.task
        holder.title.text = when {
            task != null && task.title.isNotBlank() -> task.title
            r.type == "error" -> r.message
            r.type == "pong" -> "🏓 pong"
            r.message.isNotBlank() -> r.message
            else -> ""
        }

        val detail = StringBuilder()
        if (task != null) {
            detail.append("状态：").append(statusLabel(task.status))
            if (task.project.isNotBlank()) detail.append("\n项目：").append(task.project)
            if (task.branch.isNotBlank()) detail.append("\n分支：").append(task.branch)
            if (task.summary.isNotBlank()) detail.append("\n总结：").append(task.summary)
            if (task.error.isNotBlank()) detail.append("\n错误：").append(task.error)
            if (task.commitSha.isNotBlank()) detail.append("\n提交：").append(task.commitSha.take(8))
            detail.append("\n任务ID：").append(task.id)
        }
        if (r.projects.isNotEmpty()) {
            detail.append("项目（").append(r.projects.size).append("）：")
                .append(r.projects.joinToString("、") { it.name.ifBlank { it.id } })
        }
        if (r.tasks.isNotEmpty()) {
            detail.append("任务（").append(r.tasks.size).append("）：")
            r.tasks.take(8).forEach { t ->
                detail.append("\n· [").append(statusLabel(t.status)).append("] ")
                    .append(t.title.ifBlank { t.id }).append("  ").append(t.id.take(8))
            }
        }
        holder.detail.text = detail.toString().trim()

        val bodyText = r.text
        holder.body.visibility = if (bodyText.isBlank()) View.GONE else View.VISIBLE
        holder.body.text = bodyText

        val taskId = task?.id.orEmpty()
        val showActions = taskId.isNotBlank() && (
            r.type == "task_created" || r.type == "task_status" ||
                r.type == "message_ack" || r.type == "task_ack" ||
                r.type == "task_list" || r.type == "error"
            )
        holder.actionRow.visibility = if (showActions) View.VISIBLE else View.GONE
        holder.btnUse.setOnClickListener { onUseTaskId(taskId) }
    }

    override fun getItemCount() = items.size

    private fun formatTime(ms: Long): String =
        SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(ms))
}
