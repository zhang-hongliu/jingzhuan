package com.example.migratable.emailrelay

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * 本地任务仓库（SharedPreferences）。
 * 创建任务时先落一条本地占位（带 token），邮件回执回来后按主题里的 token 回填真实任务字段。
 */
data class RelayTaskItem(
    val key: String = "",            // 本地主键 = token
    val token: String = "",          // 邮件主题里的 token，如 c1700000000000
    val id: String = "",             // 服务端任务 ID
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
    val updatedAt: Long = 0L,
    val placeholder: Boolean = true  // true=本地已提交但还没收到回执
) {
    companion object {
        fun fromJson(o: JSONObject) = RelayTaskItem(
            key = o.optString("key", ""),
            token = o.optString("token", ""),
            id = o.optString("id", ""),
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
            updatedAt = o.optLong("updatedAt", 0L),
            placeholder = o.optBoolean("placeholder", true)
        )
    }

    fun toJson() = JSONObject().apply {
        put("key", key); put("token", token); put("id", id)
        put("project", project); put("title", title)
        put("branch", branch); put("baseBranch", baseBranch); put("cicd", cicd)
        put("status", status); put("summary", summary); put("error", error)
        put("commitSha", commitSha); put("createdAt", createdAt); put("updatedAt", updatedAt)
        put("placeholder", placeholder)
    }
}

object RelayTaskStore {
    private const val NAME = "email_relay_tasks"
    private const val KEY_ITEMS = "items"
    private const val MAX = 100

    private fun sp(context: Context) =
        context.applicationContext.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    fun all(context: Context): List<RelayTaskItem> {
        val raw = sp(context).getString(KEY_ITEMS, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
                .map(RelayTaskItem::fromJson)
        } catch (t: Throwable) {
            emptyList()
        }
    }

    fun get(context: Context, key: String): RelayTaskItem? =
        all(context).firstOrNull { it.key == key }

    private fun save(context: Context, list: List<RelayTaskItem>) {
        val arr = JSONArray()
        list.take(MAX).forEach { arr.put(it.toJson()) }
        sp(context).edit().putString(KEY_ITEMS, arr.toString()).apply()
    }

    /** 创建一个 token（用作主题标记与本地主键） */
    fun newToken(): String = "c" + System.currentTimeMillis().toString()

    /** 主题里带上 token，回执回复时会原样保留在 Re: 主题中 */
    fun subjectOf(token: String): String = "新建任务 [$token]"

    /** 从回执主题解析 token */
    fun tokenOf(subject: String): String? {
        val m = Regex("\\[(c\\d+)]").find(subject) ?: return null
        return m.groupValues[1]
    }

    /** 创建后立即插入本地占位任务 */
    fun addPlaceholder(
        context: Context,
        token: String,
        title: String,
        project: String,
        branch: String,
        baseBranch: String
    ) {
        val item = RelayTaskItem(
            key = token,
            token = token,
            title = title,
            project = project,
            branch = branch,
            baseBranch = baseBranch,
            status = "pending",
            createdAt = System.currentTimeMillis(),
            placeholder = true
        )
        val list = all(context).toMutableList()
        list.removeAll { it.key == token }
        list.add(item)
        save(context, list)
    }

    /** 用邮件回复里的 task 回填/更新本地任务（按主题 token 关联） */
    fun upsertFromReplies(context: Context, replies: List<RelayReply>) {
        val list = all(context).toMutableList()
        var changed = false
        for (r in replies) {
            val t = r.task ?: continue
            val token = tokenOf(r.subject)
            var idx = if (token != null) list.indexOfFirst { it.key == token } else -1
            if (idx < 0 && t.id.isNotBlank()) {
                idx = list.indexOfFirst { it.id == t.id }
            }
            val old = if (idx >= 0) list[idx] else RelayTaskItem(
                key = token ?: t.id.ifBlank { "t-${System.currentTimeMillis()}" },
                token = token.orEmpty()
            )
            val merged = old.copy(
                id = t.id.ifBlank { old.id },
                title = t.title.ifBlank { old.title },
                project = t.project.ifBlank { old.project },
                branch = t.branch.ifBlank { old.branch },
                baseBranch = t.baseBranch.ifBlank { old.baseBranch },
                cicd = t.cicd.ifBlank { old.cicd },
                status = t.status.ifBlank { old.status },
                summary = t.summary.ifBlank { old.summary },
                error = t.error.ifBlank { old.error },
                commitSha = t.commitSha.ifBlank { old.commitSha },
                createdAt = if (t.createdAt > 0) t.createdAt else old.createdAt,
                updatedAt = if (t.updatedAt > 0) t.updatedAt else old.updatedAt,
                placeholder = false
            )
            if (idx >= 0) {
                // 只在新数据确实更新时写回，避免无意义刷新
                if (merged != old) { list[idx] = merged; changed = true }
            } else {
                list.add(merged); changed = true
            }
        }
        if (changed) save(context, list)
    }

    fun clear(context: Context) {
        sp(context).edit().remove(KEY_ITEMS).apply()
    }
}
