package com.example.migratable.emailrelay

import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.example.migratable.R
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.launch

/** 任务详情：显示任务字段 + 该任务的状态邮件记录；进入即自动拉取邮件 */
class RelayTaskDetailActivity : AppCompatActivity() {

    private var taskKey: String = ""
    private lateinit var replyAdapter: RelayReplyAdapter
    private lateinit var textStatus: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        RelayConfig.init(this)
        setContentView(R.layout.activity_relay_task_detail)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)

        taskKey = intent.getStringExtra(EXTRA_TASK_KEY).orEmpty()
        textStatus = findViewById(R.id.text_d_status)

        replyAdapter = RelayReplyAdapter()
        val list = findViewById<RecyclerView>(R.id.list_detail_replies)
        list.layoutManager = LinearLayoutManager(this)
        list.adapter = replyAdapter

        findViewById<Button>(R.id.btn_detail_refresh).setOnClickListener { pull() }

        render()
    }

    override fun onResume() {
        super.onResume()
        // 每次进入详情自动拉邮件更新状态
        pull(silent = true)
    }

    private fun pull(silent: Boolean = false) {
        lifecycleScope.launch {
            val result = RelaySync.pull(this@RelayTaskDetailActivity)
            render()
            if (!silent) {
                when (result) {
                    is SyncResult.Success -> Toast.makeText(
                        this@RelayTaskDetailActivity,
                        if (result.newCount > 0) "更新了 ${result.newCount} 条状态" else "暂无新状态",
                        Toast.LENGTH_SHORT
                    ).show()
                    is SyncResult.Failure -> Toast.makeText(
                        this@RelayTaskDetailActivity, result.message, Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    private fun render() {
        val t = RelayTaskStore.get(this, taskKey) ?: return
        findViewById<TextView>(R.id.text_d_title).text = t.title.ifBlank { "未命名任务" }
        textStatus.text = buildString {
            append("状态：")
            append(if (t.placeholder && t.status == "pending") "已提交，等待回执" else statusLabel(t.status))
            if (t.updatedAt > 0) {
                append("   ·   更新于 ")
                append(java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.getDefault())
                    .format(java.util.Date(t.updatedAt)))
            }
        }

        setOrHide(R.id.text_d_project, t.project, "项目：")
        setOrHide(
            R.id.text_d_branch,
            listOfNotNull(
                t.branch.takeIf { it.isNotBlank() }?.let { "分支：$it" },
                t.baseBranch.takeIf { it.isNotBlank() }?.let { "基线：$it" }
            ).joinToString("   "),
            ""
        )
        setOrHide(R.id.text_d_cicd, t.cicd, "CI/CD：")
        setOrHide(R.id.text_d_id, t.id, "任务ID：")

        val summary = t.summary
        findViewById<View>(R.id.text_d_summary_title).visibility =
            if (summary.isNotBlank()) View.VISIBLE else View.GONE
        setOrHide(R.id.text_d_summary, summary, "")

        setOrHide(R.id.text_d_error, t.error, "错误：")
        setOrHide(R.id.text_d_commit, t.commitSha, "提交：")

        // 关联该任务的状态邮件：按任务 ID 或主题 token 匹配
        val replies = RelayHistory.load(this).filter { r ->
            val byId = t.id.isNotBlank() && r.task?.id == t.id
            val byToken = t.token.isNotBlank() && RelayTaskStore.tokenOf(r.subject) == t.token
            byId || byToken
        }
        replyAdapter.submit(replies)
    }

    private fun setOrHide(id: Int, value: String, prefix: String) {
        val tv = findViewById<TextView>(id)
        if (value.isBlank()) {
            tv.visibility = View.GONE
        } else {
            tv.visibility = View.VISIBLE
            tv.text = prefix + value
        }
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }

    companion object {
        const val EXTRA_TASK_KEY = "task_key"
    }
}
