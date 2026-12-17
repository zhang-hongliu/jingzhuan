package com.example.migratable.emailrelay

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.migratable.NotificationHelper
import com.example.migratable.R

/** 后台定时拉取回复，有新状态/结束时发通知 */
class RelayPollWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        RelayConfig.init(applicationContext)
        if (!RelayConfig.isReady()) return Result.success()

        val result = RelayMailClient.pullReplies(RelayConfig)
        when (result) {
            is MailResult.Failure -> return Result.retry()
            is MailResult.Success -> {
                if (result.data.isEmpty()) return Result.success()

                val replies = result.data.mapNotNull { mail ->
                    val obj = RelayJson.parseDataBlock(mail.body) ?: return@mapNotNull null
                    RelayReply.fromJson(
                        obj,
                        text = RelayJson.humanText(mail.body),
                        subject = mail.subject,
                        messageId = mail.messageId
                    )
                }
                if (replies.isEmpty()) return Result.success()

                RelayHistory.append(applicationContext, replies)

                // 为值得通知的回复发一条通知（任务状态/结束/错误/新建）
                replies.filter {
                    it.type in setOf("task_created", "task_status", "message_ack", "task_ack", "error")
                }.forEach { notify(it) }
                return Result.success()
            }
        }
    }

    private fun notify(reply: RelayReply) {
        val task = reply.task
        val title = when (reply.type) {
            "task_created" -> "✅ 任务已创建"
            "error" -> "⚠️ 指令出错"
            "message_ack" -> "💬 消息已转达"
            "task_ack" -> "👍 指令已受理"
            else -> "📊 任务状态更新"
        }
        val body = when {
            reply.type == "error" -> reply.message
            task != null -> buildString {
                append(task.title.ifBlank { "任务" })
                append(" · ").append(statusLabel(task.status))
                if (task.summary.isNotBlank()) append("\n").append(task.summary.take(120))
                if (task.error.isNotBlank()) append("\n").append(task.error.take(120))
            }
            else -> reply.text.take(200)
        }.ifBlank { "收到一条新回复" }

        NotificationHelper.ensureRelayChannel(applicationContext)
        val intent = Intent(applicationContext, EmailRelayActivity::class.java).apply {
            putExtra(EmailRelayActivity.EXTRA_PULL_ON_OPEN, true)
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pending = PendingIntent.getActivity(
            applicationContext,
            (reply.time + reply.type.hashCode()).toInt(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(applicationContext, NotificationHelper.RELAY_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(pending)
            .setAutoCancel(true)
            .build()
        NotificationHelper.showRelay(applicationContext, notification, reply.type.hashCode())
    }
}
