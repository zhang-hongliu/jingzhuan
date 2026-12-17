package com.example.migratable.emailrelay

import com.sun.mail.imap.IMAPFolder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Properties
import javax.mail.Authenticator
import javax.mail.Flags
import javax.mail.Folder
import javax.mail.Message
import javax.mail.MessagingException
import javax.mail.PasswordAuthentication
import javax.mail.Session
import javax.mail.Store
import javax.mail.UIDFolder
import javax.mail.internet.InternetAddress
import javax.mail.internet.MimeMessage

/** 一封拉到的原始邮件（供解析层处理） */
data class RawMail(
    val uid: Long,
    val subject: String,
    val from: String,
    val body: String,
    val messageId: String
)

/** 邮件收发结果 */
sealed class MailResult<out T> {
    data class Success<T>(val data: T) : MailResult<T>()
    data class Failure(val message: String) : MailResult<Nothing>()
}

/**
 * 邮件收发客户端：SMTP 发指令 + IMAP 按 UID 增量拉回复。
 * 所有网络操作都在 Dispatchers.IO 上执行。
 */
object RelayMailClient {

    private fun smtpProps(cfg: RelayConfig): Properties = Properties().apply {
        put("mail.smtp.host", cfg.smtpHost)
        put("mail.smtp.port", cfg.smtpPort.toString())
        put("mail.smtp.auth", "true")
        put("mail.smtp.ssl.enable", cfg.smtpSecure.toString())
        put("mail.smtp.starttls.enable", (!cfg.smtpSecure).toString())
        put("mail.smtp.connectiontimeout", "15000")
        put("mail.smtp.timeout", "15000")
        put("mail.smtp.writetimeout", "15000")
    }

    private fun imapProps(cfg: RelayConfig): Properties = Properties().apply {
        put("mail.store.protocol", if (cfg.imapSecure) "imaps" else "imap")
        put("mail.imap.host", cfg.imapHost)
        put("mail.imap.port", cfg.imapPort.toString())
        put("mail.imap.ssl.enable", cfg.imapSecure.toString())
        put("mail.imap.starttls.enable", (!cfg.imapSecure).toString())
        put("mail.imap.connectiontimeout", "15000")
        put("mail.imap.timeout", "15000")
        // 信任系统证书链（QQ 邮箱等公共证书可正常校验；两种前缀都写以兼容 imap/imaps）
        put("mail.imap.ssl.trust", "*")
        put("mail.imaps.ssl.trust", "*")
    }

    /**
     * 发送一封纯 JSON 指令邮件。主题随意，工具端只看正文。
     * @param subject 邮件主题（可选，默认 cmd:<action>）
     * @param jsonBody 纯 JSON 字符串
     */
    suspend fun sendCommand(
        cfg: RelayConfig,
        jsonBody: String,
        subject: String = "cmd"
    ): MailResult<Unit> = withContext(Dispatchers.IO) {
        if (!cfg.isReady()) {
            return@withContext MailResult.Failure("邮箱账号或授权码未配置，请先到「邮箱设置」填写")
        }
        var transport: javax.mail.Transport? = null
        try {
            val auth = object : Authenticator() {
                override fun getPasswordAuthentication() =
                    PasswordAuthentication(cfg.user, cfg.pass)
            }
            val session = Session.getInstance(smtpProps(cfg), auth)
            val msg = MimeMessage(session).apply {
                setFrom(InternetAddress(cfg.user))
                setRecipients(Message.RecipientType.TO, InternetAddress.parse(cfg.effectiveFrom()))
                this.subject = subject
                setText(jsonBody, "UTF-8")
                saveChanges()
            }
            transport = session.getTransport("smtp")
            transport.connect(cfg.smtpHost, cfg.smtpPort, cfg.user, cfg.pass)
            transport.sendMessage(msg, msg.allRecipients)
            MailResult.Success(Unit)
        } catch (e: Throwable) {
            MailResult.Failure(friendlyError(e))
        } finally {
            try {
                transport?.close()
            } catch (_: Throwable) {
            }
        }
    }

    /**
     * IMAP 增量拉取新邮件：只取 UID > lastUid 的邮件。
     * 首次（lastUid=0）时把当前最新 UID 记为基线，不回放历史邮件，
     * 与 PC 端工具行为一致。
     *
     * @return 按 UID 升序排列的、且像工具回复的邮件列表；同时更新 cfg.lastUid
     */
    suspend fun pullReplies(cfg: RelayConfig): MailResult<List<RawMail>> = withContext(Dispatchers.IO) {
        if (!cfg.isReady()) {
            return@withContext MailResult.Failure("邮箱账号或授权码未配置，请先到「邮箱设置」填写")
        }
        var store: Store? = null
        try {
            val session = Session.getInstance(imapProps(cfg))
            store = session.getStore(if (cfg.imapSecure) "imaps" else "imap")
            store.connect(cfg.imapHost, cfg.imapPort, cfg.user, cfg.pass)

            val folder = store.getFolder("INBOX")
            folder.open(Folder.READ_ONLY)
            try {
                val uidFolder = folder as UIDFolder
                val lastUid = cfg.lastUid
                val result = mutableListOf<RawMail>()
                var maxUid = lastUid

                val messages: Array<Message> = if (lastUid > 0) {
                    // 增量：只取比上次更大的 UID
                    val from = (lastUid + 1).toInt().coerceAtLeast(1)
                    uidFolder.getMessages(from, UIDFolder.LASTUID)
                } else {
                    // 首次：拉最近 50 封，取最大 UID 作为基线，不回放历史
                    val count = folder.messageCount
                    if (count <= 0) {
                        folder.close(false)
                        return@withContext MailResult.Success(emptyList())
                    }
                    val from = (count - 49).coerceAtLeast(1)
                    val recent = folder.getMessages(from, count)
                    val max = recent.maxOfOrNull { safeUid(uidFolder, it) } ?: 0L
                    cfg.lastUid = max
                    // 首次只记基线，不解析历史，避免把旧邮件当成新回复
                    folder.close(false)
                    return@withContext MailResult.Success(emptyList())
                }

                for (msg in messages) {
                    val uid = safeUid(uidFolder, msg)
                    if (uid <= 0 || uid <= lastUid) continue
                    try {
                        val body = extractText(msg)
                        val from = (msg.from?.firstOrNull() as? InternetAddress)?.address ?: ""
                        val subject = msg.subject ?: ""
                        val messageId = (msg.getHeader("Message-ID", null)?.firstOrNull() ?: "").trim()
                        // 过滤：只保留工具回复（数据块 / 自动回复标记）。
                        // 普通人工邮件、自己发出的指令回流邮件都不解析。
                        if (RelayJson.isToolReply(body)) {
                            result.add(
                                RawMail(
                                    uid = uid,
                                    subject = subject,
                                    from = from,
                                    body = body,
                                    messageId = messageId
                                )
                            )
                        }
                    } catch (e: Throwable) {
                        // 单封解析失败不影响整体
                    }
                    if (uid > maxUid) maxUid = uid
                }
                if (maxUid > lastUid) cfg.lastUid = maxUid
                folder.close(false)
                MailResult.Success(result.sortedBy { it.uid })
            } catch (e: Throwable) {
                try { folder.close(false) } catch (_: Throwable) {}
                MailResult.Failure(friendlyError(e))
            }
        } catch (e: Throwable) {
            MailResult.Failure(friendlyError(e))
        } finally {
            try {
                store?.close()
            } catch (_: Throwable) {
            }
        }
    }

    private fun safeUid(uidFolder: UIDFolder, msg: Message): Long = try {
        uidFolder.getUID(msg)
    } catch (_: Throwable) {
        0L
    }

    /** 递归提取邮件纯文本（兼容 text/plain 与 multipart） */
    private fun extractText(part: javax.mail.Part): String {
        return try {
            val content = part.content
            when (content) {
                is String -> content
                is javax.mail.multipart.MimeMultipart -> {
                    val sb = StringBuilder()
                    for (i in 0 until content.count) {
                        val bp = content.getBodyPart(i)
                        if (bp.isMimeType("text/plain")) {
                            sb.append(extractText(bp)).append('\n')
                        }
                    }
                    sb.toString()
                }
                else -> content.toString()
            }
        } catch (e: Throwable) {
            ""
        }
    }

    /** 把底层异常转成中文可读提示 */
    private fun friendlyError(e: Throwable): String {
        val msg = e.message ?: e.javaClass.simpleName
        return when {
            msg.contains("AuthenticationFailed", true) ||
                msg.contains("authentication failed", true) ||
                msg.contains("535", true) -> "邮箱账号或授权码错误（QQ 邮箱需用 16 位授权码，不是登录密码）"
            msg.contains("UnknownHost", true) || msg.contains("connect", true) ->
                "无法连接邮箱服务器，请检查网络、服务器地址与端口：$msg"
            e is MessagingException -> "邮件操作失败：$msg"
            else -> msg
        }
    }
}
