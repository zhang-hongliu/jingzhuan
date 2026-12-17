package com.example.migratable.emailrelay

import org.json.JSONObject

/** 项目（对应文档 4.2） */
data class RelayProject(
    val id: String = "",
    val name: String = "",
    val path: String = "",
    val gitlabProjectId: String = ""
) {
    companion object {
        fun fromJson(o: JSONObject) = RelayProject(
            id = o.optString("id", ""),
            name = o.optString("name", ""),
            path = o.optString("path", ""),
            gitlabProjectId = o.optString("gitlabProjectId", "")
        )
    }

    override fun toString() = if (name.isNotBlank()) name else id
}

/** 任务（对应文档 4.1） */
data class RelayTask(
    val id: String = "",
    val projectId: String = "",
    val project: String = "",
    val title: String = "",
    val branch: String = "",
    val baseBranch: String = "",
    val cicd: String = "",
    val status: String = "",
    val summary: String = "",
    val error: String = "",
    val commitSha: String = "",
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L
) {
    companion object {
        fun fromJson(o: JSONObject) = RelayTask(
            id = o.optString("id", ""),
            projectId = o.optString("projectId", ""),
            project = o.optString("project", ""),
            title = o.optString("title", ""),
            branch = o.optString("branch", ""),
            baseBranch = o.optString("baseBranch", ""),
            cicd = o.optString("cicd", ""),
            status = o.optString("status", ""),
            summary = o.optString("summary", ""),
            error = o.optString("error", ""),
            commitSha = o.optString("commitSha", ""),
            createdAt = o.optLong("createdAt", 0L),
            updatedAt = o.optLong("updatedAt", 0L)
        )
    }
}

/**
 * 解析后的结构化回复（对应文档 4.3 的顶层 type）。
 * 所有字段都可选，缺失时给空值/空集合，保证解析永不抛异常。
 */
data class RelayReply(
    val type: String = "",
    val time: Long = 0L,
    val message: String = "",
    val task: RelayTask? = null,
    val projects: List<RelayProject> = emptyList(),
    val tasks: List<RelayTask> = emptyList(),
    /** 工具回复里的人类可读文本（数据块之前的正文，去掉首行标记） */
    val text: String = "",
    /** 收到该回复的邮件主题，用于会话关联 */
    val subject: String = "",
    /** 原始邮件 Message-ID，供 message 指令回复时关联会话 */
    val messageId: String = "",
    /** 邮件 UID，作为本地去重主键（同一封邮件反复拉取只显示一次） */
    val uid: Long = 0L
) {
    companion object {
        fun fromJson(o: JSONObject, text: String = "", subject: String = "", messageId: String = "", uid: Long = 0L): RelayReply {
            val task = if (o.has("task") && o.optJSONObject("task") != null) {
                RelayTask.fromJson(o.getJSONObject("task"))
            } else null
            val projects = o.optJSONArray("projects")?.let { arr ->
                (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }.map(RelayProject::fromJson)
            } ?: emptyList()
            val tasks = o.optJSONArray("tasks")?.let { arr ->
                (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }.map(RelayTask::fromJson)
            } ?: emptyList()
            return RelayReply(
                type = o.optString("type", ""),
                time = o.optLong("time", 0L),
                message = o.optString("message", ""),
                task = task,
                projects = projects,
                tasks = tasks,
                text = text,
                subject = subject,
                messageId = messageId,
                uid = uid
            )
        }
    }
}

/** 人类可读的状态文案 */
fun statusLabel(status: String): String = when (status.trim().lowercase()) {
    "pending" -> "待执行"
    "running" -> "执行中"
    "done" -> "已完成"
    "failed" -> "失败"
    "canceled", "cancelled" -> "已取消"
    else -> status.ifBlank { "未知" }
}

/** 回复类型对应的图标 */
fun typeIcon(type: String): String = when (type) {
    "pong" -> "🏓"
    "project_list" -> "📁"
    "task_list" -> "📋"
    "task_created" -> "✅"
    "task_status" -> "📊"
    "message_ack" -> "💬"
    "task_ack" -> "👍"
    "error" -> "⚠️"
    "notice" -> "ℹ️"
    else -> "📧"
}
