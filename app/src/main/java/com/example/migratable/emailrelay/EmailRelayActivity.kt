package com.example.migratable.emailrelay

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.example.migratable.R
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.launch

/** 邮箱中转站主界面：发指令 + 拉回复。所有指令字段可选可填。 */
class EmailRelayActivity : AppCompatActivity() {

    private lateinit var spinnerAction: Spinner
    private lateinit var spinnerProject: Spinner
    private lateinit var editProject: EditText
    private lateinit var editTitle: EditText
    private lateinit var editDescription: EditText
    private lateinit var editBranch: EditText
    private lateinit var editBaseBranch: EditText
    private lateinit var editCicd: EditText
    private lateinit var editModel: EditText
    private lateinit var editTaskId: EditText
    private lateinit var editText: EditText
    private lateinit var editLimit: EditText
    private lateinit var textStatus: TextView
    private lateinit var textEmpty: TextView
    private lateinit var adapter: RelayReplyAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        RelayConfig.init(this)
        setContentView(R.layout.activity_email_relay)

        bindViews()
        setupSpinners()
        setupList()

        findViewById<Button>(R.id.btn_settings).setOnClickListener {
            startActivity(Intent(this, RelaySettingsActivity::class.java))
        }
        findViewById<Button>(R.id.btn_refresh).setOnClickListener { pull() }
        findViewById<Button>(R.id.btn_send).setOnClickListener { send() }
        findViewById<Button>(R.id.btn_clear).setOnClickListener {
            RelayHistory.clear(this)
            adapter.submit(emptyList())
            updateEmpty()
        }

        refreshStatus()
        adapter.submit(RelayHistory.load(this))
        updateEmpty()

        // 处理从通知点进来的情况：进入即拉取一次
        if (intent?.getBooleanExtra(EXTRA_PULL_ON_OPEN, false) == true) pull()
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
    }

    private fun bindViews() {
        spinnerAction = findViewById(R.id.spinner_action)
        spinnerProject = findViewById(R.id.spinner_project)
        editProject = findViewById(R.id.edit_project)
        editTitle = findViewById(R.id.edit_title)
        editDescription = findViewById(R.id.edit_description)
        editBranch = findViewById(R.id.edit_branch)
        editBaseBranch = findViewById(R.id.edit_base_branch)
        editCicd = findViewById(R.id.edit_cicd)
        editModel = findViewById(R.id.edit_model)
        editTaskId = findViewById(R.id.edit_task_id)
        editText = findViewById(R.id.edit_text)
        editLimit = findViewById(R.id.edit_limit)
        textStatus = findViewById(R.id.text_status)
        textEmpty = findViewById(R.id.text_empty)
    }

    private fun setupSpinners() {
        spinnerAction.adapter = ArrayAdapter(
            this, android.R.layout.simple_spinner_dropdown_item, RelayJson.ACTIONS
        )
        val projectLabels = listOf("— 选择项目（可选）—") + RelayJson.PROJECTS.map { "${it.key} · ${it.name}" }
        spinnerProject.adapter = ArrayAdapter(
            this, android.R.layout.simple_spinner_dropdown_item, projectLabels
        )
        spinnerProject.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>, view: View?, pos: Int, id: Long) {
                if (pos <= 0) return // 提示项，不填入
                val p = RelayJson.PROJECTS[pos - 1]
                editProject.setText(p.key)
                val branch = p.branches.firstOrNull().orEmpty()
                editBranch.setText(branch)
                editBaseBranch.setText(RelayJson.baseBranchOf(branch))
                editCicd.setText(RelayJson.cicdOf(p.key))
            }

            override fun onNothingSelected(parent: AdapterView<*>) {}
        }
    }

    private fun setupList() {
        adapter = RelayReplyAdapter { taskId ->
            editTaskId.setText(taskId)
            editTaskId.requestFocus()
            Toast.makeText(this, "已填入任务ID，可继续发 message / status / cancel 等指令", Toast.LENGTH_SHORT).show()
        }
        val list = findViewById<RecyclerView>(R.id.list_replies)
        list.layoutManager = LinearLayoutManager(this)
        list.adapter = adapter
    }

    private fun refreshStatus() {
        textStatus.text = if (RelayConfig.isReady()) {
            "已配置：${RelayConfig.user}  →  收件人 ${RelayConfig.effectiveFrom()}"
        } else {
            "未配置邮箱，点右上角「设置」填写账号与授权码"
        }
    }

    private fun currentAction(): String =
        spinnerAction.selectedItem?.toString() ?: "ping"

    private fun send() {
        val action = currentAction()
        val json = RelayJson.buildCommand(
            action = action,
            project = text(editProject),
            title = text(editTitle),
            description = text(editDescription),
            branch = text(editBranch),
            baseBranch = text(editBaseBranch),
            cicd = text(editCicd),
            model = text(editModel),
            taskId = text(editTaskId),
            text = text(editText),
            limit = text(editLimit)
        )
        setBusy(true, "正在发送 $action 指令…")
        lifecycleScope.launch {
            val result = RelayMailClient.sendCommand(RelayConfig, json, subject = "cmd:$action")
            setBusy(false)
            when (result) {
                is MailResult.Success -> {
                    Toast.makeText(
                        this@EmailRelayActivity,
                        "指令已发送（$action），AI Console 拉取后会回复",
                        Toast.LENGTH_LONG
                    ).show()
                    // 发完自动拉一次回执（工具通常很快回）
                    editDescription.text?.clear()
                    editText.text?.clear()
                    pullInternal(silent = true)
                }
                is MailResult.Failure -> Toast.makeText(
                    this@EmailRelayActivity, result.message, Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    private fun pull() {
        if (!RelayConfig.isReady()) {
            Toast.makeText(this, "请先到「设置」填写邮箱账号与授权码", Toast.LENGTH_SHORT).show()
            return
        }
        setBusy(true, "正在拉取回复…")
        lifecycleScope.launch { pullInternal(silent = false, doneBusy = true) }
    }

    private suspend fun pullInternal(silent: Boolean, doneBusy: Boolean = false) {
        val result = RelayMailClient.pullReplies(RelayConfig)
        if (doneBusy) setBusy(false)
        when (result) {
            is MailResult.Success -> {
                val replies = result.data.mapNotNull { mail ->
                    val obj = RelayJson.parseDataBlock(mail.body) ?: return@mapNotNull null
                    RelayReply.fromJson(
                        obj,
                        text = RelayJson.humanText(mail.body),
                        subject = mail.subject,
                        messageId = mail.messageId
                    )
                }
                RelayHistory.append(this@EmailRelayActivity, replies)
                adapter.submit(RelayHistory.load(this@EmailRelayActivity))
                updateEmpty()
                if (!silent) {
                    val n = replies.size
                    Toast.makeText(
                        this@EmailRelayActivity,
                        if (n > 0) "拉到 $n 条新回复" else "没有新回复",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
            is MailResult.Failure -> {
                if (!silent) Toast.makeText(this@EmailRelayActivity, result.message, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun updateEmpty() {
        textEmpty.visibility = if (adapter.itemCount == 0) View.VISIBLE else View.GONE
    }

    private fun setBusy(busy: Boolean, msg: String = "") {
        findViewById<Button>(R.id.btn_send).isEnabled = !busy
        findViewById<Button>(R.id.btn_refresh).isEnabled = !busy
        if (busy && msg.isNotBlank()) {
            textStatus.text = msg
        } else if (!busy) {
            refreshStatus()
        }
    }

    private fun text(e: EditText) = e.text.toString().trim()

    companion object {
        const val EXTRA_PULL_ON_OPEN = "pull_on_open"
    }
}
