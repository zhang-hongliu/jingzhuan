package com.example.migratable.emailrelay

import android.content.Context
import android.content.SharedPreferences

/**
 * 邮箱中转站配置（SharedPreferences 持久化）。
 *
 * 所有字段都是「可选、可填」：留空时走内置默认值或不设置，
 * 不会因为某一项为空而阻止使用。QQ 邮箱按文档给出默认服务器/端口。
 */
object RelayConfig {
    private const val NAME = "email_relay_prefs"

    // ---- 键 ----
    private const val K_IMAP_HOST = "imap_host"
    private const val K_IMAP_PORT = "imap_port"
    private const val K_IMAP_SECURE = "imap_secure"
    private const val K_SMTP_HOST = "smtp_host"
    private const val K_SMTP_PORT = "smtp_port"
    private const val K_SMTP_SECURE = "smtp_secure"
    private const val K_USER = "mail_user"
    private const val K_PASS = "mail_pass"
    private const val K_FROM = "mail_from"          // 允许发件人；同时作为 App 发件的收件人
    private const val K_POLL_MIN = "poll_minutes"    // App 拉取间隔（分钟）
    private const val K_AUTO_POLL = "auto_poll"      // 是否开启后台轮询
    private const val K_LAST_UID = "last_uid"        // IMAP 增量拉取的进度

    // ---- 默认值（QQ 邮箱）----
    const val DEFAULT_IMAP_HOST = "imap.qq.com"
    const val DEFAULT_IMAP_PORT = 993
    const val DEFAULT_SMTP_HOST = "smtp.qq.com"
    const val DEFAULT_SMTP_PORT = 465
    const val DEFAULT_POLL_MIN = 5

    private fun sp(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    var imapHost: String
        get() = get(K_IMAP_HOST, DEFAULT_IMAP_HOST)
        set(v) = put(K_IMAP_HOST, v)

    var imapPort: Int
        get() = getInt(K_IMAP_PORT, DEFAULT_IMAP_PORT)
        set(v) = putInt(K_IMAP_PORT, v)

    var imapSecure: Boolean
        get() = getBool(K_IMAP_SECURE, true)
        set(v) = putBool(K_IMAP_SECURE, v)

    var smtpHost: String
        get() = get(K_SMTP_HOST, DEFAULT_SMTP_HOST)
        set(v) = put(K_SMTP_HOST, v)

    var smtpPort: Int
        get() = getInt(K_SMTP_PORT, DEFAULT_SMTP_PORT)
        set(v) = putInt(K_SMTP_PORT, v)

    var smtpSecure: Boolean
        get() = getBool(K_SMTP_SECURE, true)
        set(v) = putBool(K_SMTP_SECURE, v)

    var user: String
        get() = get(K_USER, "")
        set(v) = put(K_USER, v)

    var pass: String
        get() = get(K_PASS, "")
        set(v) = put(K_PASS, v)

    var from: String
        get() = get(K_FROM, "")
        set(v) = put(K_FROM, v)

    var pollMinutes: Int
        get() = getInt(K_POLL_MIN, DEFAULT_POLL_MIN)
        set(v) = putInt(K_POLL_MIN, v.coerceIn(1, 720))

    var autoPoll: Boolean
        get() = getBool(K_AUTO_POLL, false)
        set(v) = putBool(K_AUTO_POLL, v)

    var lastUid: Long
        get() = getLong(K_LAST_UID, 0L)
        set(v) = putLong(K_LAST_UID, v)

    /** 配置是否足以收发邮件：账号 + 密码/授权码 必填，其余都有默认值 */
    fun isReady(): Boolean = user.isNotBlank() && pass.isNotBlank()

    /** 收件人/允许发件人：未单独填写时默认等于自己的邮箱账号 */
    fun effectiveFrom(): String = from.ifBlank { user }

    // ---- 底层读写 ----
    private fun get(k: String, def: String): String = spApp.get().getString(k, def) ?: def
    private fun getInt(k: String, def: Int): Int = spApp.get().getInt(k, def)
    private fun getLong(k: String, def: Long): Long = spApp.get().getLong(k, def)
    private fun getBool(k: String, def: Boolean): Boolean = spApp.get().getBoolean(k, def)
    private fun put(k: String, v: String) = spApp.get().edit().putString(k, v).apply()
    private fun putInt(k: String, v: Int) = spApp.get().edit().putInt(k, v).apply()
    private fun putLong(k: String, v: Long) = spApp.get().edit().putLong(k, v).apply()
    private fun putBool(k: String, v: Boolean) = spApp.get().edit().putBoolean(k, v).apply()

    // 延迟持有 applicationContext，避免把 Context 静态持有导致泄漏
    private object spApp {
        private var ref: android.content.SharedPreferences? = null
        private var appCtx: Context? = null

        fun get(): SharedPreferences {
            val ctx = appCtx ?: throw IllegalStateException("RelayConfig 未初始化，请先调用 RelayConfig.init(context)")
            return ref ?: sp(ctx).also { ref = it }
        }

        fun init(context: Context) {
            appCtx = context.applicationContext
            ref = sp(context.applicationContext)
        }
    }

    /** 在 Application/Activity 启动时调用一次即可 */
    fun init(context: Context) = spApp.init(context)
}
