package com.example.migratable.emailrelay

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * 回复历史本地存储（SharedPreferences 存 JSON 数组）。
 * 只保留最近若干条，按时间倒序展示。纯本地，不涉及数据库迁移。
 */
object RelayHistory {
    private const val NAME = "email_relay_history"
    private const val KEY_ITEMS = "items"
    private const val MAX = 100

    private fun sp(context: Context) =
        context.applicationContext.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    fun load(context: Context): List<RelayReply> {
        val raw = sp(context).getString(KEY_ITEMS, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
                .map { RelayReply.fromJson(it.optJSONObject("data") ?: JSONObject(), it.optString("text", "")) }
        } catch (t: Throwable) {
            emptyList()
        }
    }

    fun append(context: Context, replies: List<RelayReply>) {
        if (replies.isEmpty()) return
        val existing = load(context).toMutableList()
        existing.addAll(replies)
        val arr = JSONArray()
        existing.take(MAX).forEach { r ->
            val wrap = JSONObject()
            wrap.put("data", JSONObject().apply {
                put("type", r.type)
                put("time", r.time)
                put("message", r.message)
                put("subject", r.subject)
                put("messageId", r.messageId)
                if (r.task != null) put("task", JSONObject().apply {
                    put("id", r.task.id); put("project", r.task.project); put("title", r.task.title)
                    put("branch", r.task.branch); put("status", r.task.status)
                    put("summary", r.task.summary); put("error", r.task.error)
                    put("commitSha", r.task.commitSha); put("cicd", r.task.cicd)
                })
            })
            wrap.put("text", r.text)
            arr.put(wrap)
        }
        sp(context).edit().putString(KEY_ITEMS, arr.toString()).apply()
    }

    fun clear(context: Context) {
        sp(context).edit().remove(KEY_ITEMS).apply()
        RelayConfig.lastUid = 0L
    }
}
