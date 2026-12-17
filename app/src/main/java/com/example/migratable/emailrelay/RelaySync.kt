package com.example.migratable.emailrelay

import android.content.Context

/** 拉取结果 */
sealed class SyncResult {
    data class Success(val newCount: Int) : SyncResult()
    data class Failure(val message: String) : SyncResult()
}

/** 邮件同步：拉回复 → 解析 → 存历史 → 回填本地任务，主页与详情页共用 */
object RelaySync {
    suspend fun pull(context: Context): SyncResult {
        RelayConfig.init(context)
        if (!RelayConfig.isReady()) {
            return SyncResult.Failure("邮箱未配置，请先到设置填写账号与授权码")
        }
        return when (val result = RelayMailClient.pullReplies(RelayConfig)) {
            is MailResult.Success -> {
                val replies = result.data.mapNotNull { RelayJson.toReply(it) }
                if (replies.isNotEmpty()) {
                    RelayHistory.append(context, replies)
                    RelayTaskStore.upsertFromReplies(context, replies)
                }
                SyncResult.Success(replies.size)
            }
            is MailResult.Failure -> SyncResult.Failure(result.message)
        }
    }
}
