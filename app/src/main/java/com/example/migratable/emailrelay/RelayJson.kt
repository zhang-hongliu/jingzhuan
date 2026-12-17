package com.example.migratable.emailrelay

import org.json.JSONObject

/**
 * 协议编解码层：
 * - 构造指令 JSON（所有字段可选可填，留空则不写入）
 * - 解析工具回复里的 ---AICONSOLE-DATA--- 数据块
 * - 内置项目 / 分支清单（来自对接文档，写死）
 */
object RelayJson {
    private const val DATA_START = "---AICONSOLE-DATA---"
    private const val DATA_END = "---END-AICONSOLE-DATA---"
    const val AUTO_MARK = "【AI Console 自动回复】"

    val ACTIONS = listOf("ping", "projects", "list", "status", "create", "message", "run", "cancel", "publish")

    /**
     * 构造指令 JSON。所有字段都是可选、可填：
     * 只有非空字符串才会被写入 JSON，limit 只有在合法数字时才写入。
     * action 一定写入（默认 ping）。
     */
    fun buildCommand(
        action: String,
        project: String = "",
        title: String = "",
        description: String = "",
        branch: String = "",
        baseBranch: String = "",
        cicd: String = "",
        model: String = "",
        taskId: String = "",
        text: String = "",
        limit: String = ""
    ): String {
        val o = JSONObject()
        o.put("action", action.ifBlank { "ping" }.trim().lowercase())
        putIfNotBlank(o, "project", project)
        putIfNotBlank(o, "title", title)
        putIfNotBlank(o, "description", description)
        putIfNotBlank(o, "branch", branch)
        putIfNotBlank(o, "baseBranch", baseBranch)
        putIfNotBlank(o, "cicd", cicd)
        putIfNotBlank(o, "model", model)
        putIfNotBlank(o, "taskId", taskId)
        putIfNotBlank(o, "text", text)
        val lim = limit.trim().toIntOrNull()
        if (lim != null) o.put("limit", lim.coerceIn(1, 50))
        return o.toString()
    }

    private fun putIfNotBlank(o: JSONObject, key: String, value: String) {
        if (value.trim().isNotBlank()) o.put(key, value.trim())
    }

    /**
     * 从邮件正文解析结构化数据块。返回 null 表示该邮件不是指令回复。
     * 解析全程容错，任何异常都当作「无数据块」。
     */
    fun parseDataBlock(body: String): JSONObject? {
        val s = body.indexOf(DATA_START)
        val e = body.indexOf(DATA_END)
        if (s < 0 || e < 0 || e <= s) return null
        val raw = body.substring(s + DATA_START.length, e).trim()
        if (raw.isBlank()) return null
        return try {
            val obj = JSONObject(raw)
            // 必须有 type 才算有效回复
            if (obj.has("type")) obj else null
        } catch (t: Throwable) {
            null
        }
    }

    /** 提取数据块之前的人类可读正文（去掉首行自动回复标记） */
    fun humanText(body: String): String {
        var text = body
        val e = body.indexOf(DATA_START)
        if (e >= 0) text = body.substring(0, e)
        return text.lineSequence()
            .dropWhile { it.trim().isBlank() || it.trim() == AUTO_MARK }
            .joinToString("\n")
            .trim()
    }

    /** 判断一封邮件是否为工具回复：数据块标记 或 首行自动回复标记 */
    fun isToolReply(body: String): Boolean =
        body.contains(DATA_START) || body.trim().startsWith(AUTO_MARK)

    /**
     * 把一封工具回复邮件转成可展示的 RelayReply。
     * 有数据块就按结构化解析；只有自动回复标记（如普通邮件创建任务的完成通知）则
     * 降级为 notice，用人类可读正文展示，确保「完成邮件」不会因为没数据块而被丢弃。
     */
    fun toReply(mail: com.example.migratable.emailrelay.RawMail): RelayReply? {
        val text = humanText(mail.body)
        val obj = parseDataBlock(mail.body)
        return if (obj != null) {
            RelayReply.fromJson(
                obj, text = text, subject = mail.subject,
                messageId = mail.messageId, uid = mail.uid
            )
        } else {
            RelayReply(
                type = "notice",
                text = text,
                message = text,
                subject = mail.subject,
                messageId = mail.messageId,
                uid = mail.uid
            )
        }
    }

    // ================= 内置清单（写死，来自文档） =================

    data class BuiltinProject(
        val key: String,
        val name: String,
        val path: String,
        val gitlabId: String = "",
        val branches: List<String> = emptyList()
    )

    /** project 字段可填的 6 个项目；branches 内置该项目文档列出的全部分支（个人分支 + 目标分支） */
    val PROJECTS = listOf(
        BuiltinProject("d", "demo", "D:/workspace/demo", "", listOf("dev", "master")),
        BuiltinProject(
            "pl", "platform-local", "D:/workspacenew/platform-local", "1929",
            listOf(
                "person-zh-7.16.5.10", "person-zh-7.16.5.10-xinda", "person-zh-7.16.5.6",
                "person-zh-7.16.5.8", "person-zh-7.16.3.4-tongyong-3.0",
                "feature-7.16.5.10", "feature-7.16.5.10-xinda", "feature-7.16.5.6",
                "feature-7.16.5.8", "feature-7.16.3.4-tongyong-3.0"
            )
        ),
        BuiltinProject(
            "u", "uc", "D:/workspacenew/uc", "1325",
            listOf(
                "person-zh-6.11.2-guojin-9.1.0.10", "person-zh-6.11.2-guojin-9.1.0.8",
                "person-zh-6.11.2-guojin-9.1.0.6", "person-zh-6.11.2-guojin-9.1.0.4",
                "person-zh-7.6.16.2-lexin",
                "feature-6.11.2-guojin-9.1.0.10", "feature-6.11.2-guojin-9.1.0.8",
                "feature-6.11.2-guojin-9.1.0.6", "feature-6.11.2-guojin-9.1.0.4",
                "feature-7.6.16.2-lexin"
            )
        ),
        BuiltinProject(
            "pp", "platform-parent", "D:/workspacenew/platform-parent", "",
            listOf(
                "feature-kjq-1.0.0", "feature-7.16.5.10", "feature-7.16.5.10-xinda",
                "feature-7.16.5.8", "feature-7.16.5.6", "feature-7.16.3.4-tongyong"
            )
        ),
        BuiltinProject(
            "p", "platform", "D:/workspacenew/platform", "1027",
            listOf(
                "person-zh-v6.7.3.0-lianxiang", "person-zh-V6.7.8.0",
                "feature-V6.7.3.0-LX", "feature-V6.7.8.0",
                "feature-6.11.2-guojin-9.1.0.6", "feature-6.11.2-guojin_9.1",
                "feature-V6.10.0.2_langchao_4.0-compliance"
            )
        ),
        BuiltinProject(
            "g", "platform-globalsign", "D:/workspacenew/platform-globalsign", "",
            listOf("person-zh-V1.0-dev", "main")
        )
    )

    /** 根据分支推基础分支：person-zh-X -> feature-X（文档约定） */
    fun baseBranchOf(branch: String): String {
        val b = branch.trim()
        if (b.startsWith("person-zh-")) {
            val suffix = b.removePrefix("person-zh-")
            // platform 的 lianxiang 特例见文档：person-zh-v6.7.3.0-lianxiang -> feature-V6.7.3.0-LX
            if (suffix.equals("v6.7.3.0-lianxiang", ignoreCase = true)) return "feature-V6.7.3.0-LX"
            return "feature-$suffix"
        }
        return ""
    }

    /** 根据项目推 cicd：uc 目录默认 ucicd，其它默认 pcicd */
    fun cicdOf(projectOrPath: String): String {
        val v = projectOrPath.trim().lowercase()
        return if (v == "u" || v == "uc" || v.endsWith("/uc")) "ucicd" else "pcicd"
    }

    fun findProject(key: String): BuiltinProject? {
        val v = key.trim().lowercase()
        if (v.isBlank()) return null
        return PROJECTS.find {
            it.key.equals(v, true) || it.name.equals(v, true) ||
                it.gitlabId == v || it.path.lowercase() == v
        }
    }
}
