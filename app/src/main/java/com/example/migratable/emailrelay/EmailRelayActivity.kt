package com.example.migratable.emailrelay

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.ArrayAdapter
import android.widget.AutoCompleteTextView
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.example.migratable.R
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.launch

/**
 * 新建任务界面：只通过邮件发 create 指令。
 * 项目 / 分支 / 基线分支 均内置下拉可选，同时可手填、可留空；描述可留空。
 */
class EmailRelayActivity : AppCompatActivity() {

    private lateinit var editProject: AutoCompleteTextView
    private lateinit var editBranch: AutoCompleteTextView
    private lateinit var editBaseBranch: AutoCompleteTextView
    private lateinit var editDescription: EditText
    private lateinit var textStatus: TextView
    private lateinit var textEmpty: TextView
    private lateinit var adapter: RelayReplyAdapter

    private lateinit var branchAdapter: ArrayAdapter<String>
    private lateinit var baseBranchAdapter: ArrayAdapter<String>

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        RelayConfig.init(this)
        setContentView(R.layout.activity_email_relay)

        bindViews()
        setupAutocomplete()
        setupList()

        findViewById<Button>(R.id.btn_settings).setOnClickListener {
            startActivity(Intent(this, RelaySettingsActivity::class.java))
        }
        findViewById<Button>(R.id.btn_refresh).setOnClickListener { pull() }
        findViewById<Button>(R.id.btn_send).setOnClickListener { createTask() }
        findViewById<Button>(R.id.btn_clear).setOnClickListener {
            RelayHistory.clear(this)
            adapter.submit(emptyList())
            updateEmpty()
        }

        refreshStatus()
        adapter.submit(RelayHistory.load(this))
        updateEmpty()

        // 从通知点进来时立即拉取一次
        if (intent?.getBooleanExtra(EXTRA_PULL_ON_OPEN, false) == true) pull()
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
    }

    private fun bindViews() {
        editProject = findViewById(R.id.edit_project)
        editBranch = findViewById(R.id.edit_branch)
        editBaseBranch = findViewById(R.id.edit_base_branch)
        editDescription = findViewById(R.id.edit_description)
        textStatus = findViewById(R.id.text_status)
        textEmpty = findViewById(R.id.text_empty)
    }

    /** 项目下拉：选中项目后把该项目的全部分支载入分支/基线分支下拉；也允许手填其它值 */
    private fun setupAutocomplete() {
        val projectNames = RelayJson.PROJECTS.map { "${it.key} · ${it.name}" }
        val projectAdapter = ArrayAdapter(
            this, android.R.layout.simple_dropdown_item_1line, projectNames
        )
        editProject.setAdapter(projectAdapter)
        editProject.threshold = 1
        editProject.setOnItemClickListener { _, _, pos, _ ->
            val p = RelayJson.PROJECTS[pos]
            applyProjectBranches(p)
            editProject.setSelection(editProject.text?.length ?: 0)
        }

        branchAdapter = ArrayAdapter(
            this, android.R.layout.simple_dropdown_item_1line, mutableListOf<String>()
        )
        baseBranchAdapter = ArrayAdapter(
            this, android.R.layout.simple_dropdown_item_1line, mutableListOf<String>()
        )
        editBranch.setAdapter(branchAdapter)
        editBaseBranch.setAdapter(baseBranchAdapter)
        editBranch.threshold = 1
        editBaseBranch.threshold = 1
        showAllBranchSuggestions()

        // 点击输入框即展开候选（threshold=1 时空文本不弹，这里主动弹）
        editBranch.setOnClickListener { editBranch.showDropDown() }
        editBaseBranch.setOnClickListener { editBaseBranch.showDropDown() }
        editProject.setOnClickListener { editProject.showDropDown() }
    }

    /** 未选具体项目时，给出所有项目的分支合集作为候选 */
    private fun showAllBranchSuggestions() {
        val all = RelayJson.PROJECTS.flatMap { it.branches }.distinct()
        branchAdapter.clear(); branchAdapter.addAll(all); branchAdapter.notifyDataSetChanged()
        baseBranchAdapter.clear(); baseBranchAdapter.addAll(all); baseBranchAdapter.notifyDataSetChanged()
    }

    /** 选中项目后：分支候选 = 该项目全部分支；自动带出推荐值和基线分支（仍可改/清空） */
    private fun applyProjectBranches(p: RelayJson.BuiltinProject) {
        branchAdapter.clear(); branchAdapter.addAll(p.branches); branchAdapter.notifyDataSetChanged()
        baseBranchAdapter.clear(); baseBranchAdapter.addAll(p.branches); baseBranchAdapter.notifyDataSetChanged()
        val recommended = p.branches.firstOrNull { it.startsWith("person-zh-") }
            ?: p.branches.firstOrNull().orEmpty()
        editBranch.setText(recommended)
        editBaseBranch.setText(RelayJson.baseBranchOf(recommended))
        // 输入的是 "key · name"，真正下发时 findProject 会同时识别 key 和 name
        editProject.setText(p.key)
        editProject.setSelection(editProject.text?.length ?: 0)
    }

    private fun setupList() {
        adapter = RelayReplyAdapter()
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

    /** 只发 create：字段全部可选可填，留空则不写入 JSON */
    private fun createTask() {
        val json = RelayJson.buildCommand(
            action = "create",
            project = text(editProject),
            branch = text(editBranch),
            baseBranch = text(editBaseBranch),
            description = text(editDescription)
        )
        setBusy(true, "正在提交新建任务…")
        lifecycleScope.launch {
            val result = RelayMailClient.sendCommand(RelayConfig, json, subject = "新建任务")
            setBusy(false)
            when (result) {
                is MailResult.Success -> {
                    Toast.makeText(
                        this@EmailRelayActivity,
                        "任务已提交，AI Console 拉取后会创建并开始执行",
                        Toast.LENGTH_LONG
                    ).show()
                    editDescription.text?.clear()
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
        setBusy(true, "正在拉取任务状态…")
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
                        if (n > 0) "拉到 $n 条新状态" else "暂无新状态",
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
