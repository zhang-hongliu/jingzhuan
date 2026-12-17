package com.example.migratable.emailrelay

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * 回复历史本地存储（SharedPreferences 存 JSON 数组）。
 * 按邮件 UID 去重：每次扫描最近若干封时，同一封邮件只保留一条；
 * 任务的不同状态是不同邮件（不同 UID），会各自新增，能看到完整状态变化。
 */
object RelayHistory {
    private const val NAME = "email_relay_history"
    private const val KEY_ITEMS = "items"
    private const val MAX = 200

    private fun sp(context: Context) =
        context.applicationContext.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    fun load(context: Context): List<RelayReply> {
        val raw = sp(context).getString(KEY_ITEMS, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
                .map {
                    val data = it.optJSONObject("data") ?: JSONObject()
                    RelayReply.fromJson(
                        data,
                        text = it.optString("text", ""),
                        subject = data.optString("subject", ""),
                        messageId = data.optString("messageId", ""),
                        uid = data.optLong("uid", 0L)
                    )
                }
        } catch (t: Throwable) {
            emptyList()
        }
    }

    /** 按 uid 去重合并；同一封用最新内容覆盖，不同状态邮件各自保留 */
    fun append(context: Context, replies: List<RelayReply>) {
        if (replies.isEmpty()) return
        val merged = LinkedHashMap<Long, RelayReply>()
        // 旧的在前，新的在后（后写覆盖同 uid）
        load(context).forEach { merged[it.uid] = it }
        replies.forEach { merged[it.uid] = it }

        val arr = JSONArray()
        // 按 uid 升序，取最近 MAX 条
        merged.values.sortedBy { it.uid }.takeLast(MAX).forEach { r ->
            val data = JSONObject().apply {
                put("type", r.type)
                put("time", r.time)
                put("message", r.message)
                put("subject", r.subject)
                put("messageId", r.messageId)
                put("uid", r.uid)
                if (r.task != null) put("task", JSONObject().apply {
                    put("id", r.task.id); put("project", r.task.project); put("title", r.task.title)
                    put("branch", r.task.branch); put("status", r.task.status)
                    put("summary", r.task.summary); put("error", r.task.error)
                    put("commitSha", r.task.commitSha); put("cicd", r.task.cicd)
                })
            }
            val wrap = JSONObject().apply {
                put("data", data)
                put("text", r.text)
            }
            arr.put(wrap)
        }
        sp(context).edit().putString(KEY_ITEMS, arr.toString()).apply()
    }

    fun clear(context: Context) {
        sp(context).edit().remove(KEY_ITEMS).apply()
        RelayConfig.lastUid = 0L
    }
}
