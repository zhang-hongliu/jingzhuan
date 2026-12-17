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
 * - 创建后立即在本地生成任务卡片（待回执）
 * - 点任务进详情看状态
 * - 每次进入页面自动拉邮件更新
 */
class EmailRelayActivity : AppCompatActivity() {

    private lateinit var editProject: AutoCompleteTextView
    private lateinit var editBranch: AutoCompleteTextView
    private lateinit var editBaseBranch: AutoCompleteTextView
    private lateinit var editDescription: EditText
    private lateinit var textStatus: TextView
    private lateinit var textEmpty: TextView
    private lateinit var taskAdapter: RelayTaskAdapter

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
        findViewById<Button>(R.id.btn_refresh).setOnClickListener { pull(showToast = true) }
        findViewById<Button>(R.id.btn_send).setOnClickListener { createTask() }
        findViewById<Button>(R.id.btn_clear).setOnClickListener {
            RelayTaskStore.clear(this)
            RelayHistory.clear(this)
            refreshTaskList()
        }

        refreshStatus()
        refreshTaskList()

        // 从通知点进来时立即拉取一次（onResume 也会拉，这里再由 extra 触发一次带提示的）
        if (intent?.getBooleanExtra(EXTRA_PULL_ON_OPEN, false) == true) {
            pull(showToast = true)
        }
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
        // 每次进入页面自动拉邮件更新任务状态
        pull(showToast = false)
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
            applyProjectBranches(RelayJson.PROJECTS[pos])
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

        editBranch.setOnClickListener { editBranch.showDropDown() }
        editBaseBranch.setOnClickListener { editBaseBranch.showDropDown() }
        editProject.setOnClickListener { editProject.showDropDown() }
    }

    private fun showAllBranchSuggestions() {
        val all = RelayJson.PROJECTS.flatMap { it.branches }.distinct()
        branchAdapter.clear(); branchAdapter.addAll(all); branchAdapter.notifyDataSetChanged()
        baseBranchAdapter.clear(); baseBranchAdapter.addAll(all); baseBranchAdapter.notifyDataSetChanged()
    }

    private fun applyProjectBranches(p: RelayJson.BuiltinProject) {
        branchAdapter.clear(); branchAdapter.addAll(p.branches); branchAdapter.notifyDataSetChanged()
        baseBranchAdapter.clear(); baseBranchAdapter.addAll(p.branches); baseBranchAdapter.notifyDataSetChanged()
        val recommended = p.branches.firstOrNull { it.startsWith("person-zh-") }
            ?: p.branches.firstOrNull().orEmpty()
        editBranch.setText(recommended)
        editBaseBranch.setText(RelayJson.baseBranchOf(recommended))
        editProject.setText(p.key)
        editProject.setSelection(editProject.text?.length ?: 0)
    }

    private fun setupList() {
        taskAdapter = RelayTaskAdapter { item ->
            val intent = Intent(this, RelayTaskDetailActivity::class.java)
            intent.putExtra(RelayTaskDetailActivity.EXTRA_TASK_KEY, item.key)
            startActivity(intent)
        }
        val list = findViewById<RecyclerView>(R.id.list_tasks)
        list.layoutManager = LinearLayoutManager(this)
        list.adapter = taskAdapter
    }

    private fun refreshTaskList() {
        taskAdapter.submit(RelayTaskStore.all(this))
        textEmpty.visibility = if (taskAdapter.itemCount == 0) View.VISIBLE else View.GONE
    }

    private fun refreshStatus() {
        textStatus.text = if (RelayConfig.isReady()) {
            "已配置：${RelayConfig.user}  →  收件人 ${RelayConfig.effectiveFrom()}"
        } else {
            "未配置邮箱，点右上角「设置」填写账号与授权码"
        }
    }

    /** 创建任务：先本地落一条占位任务，再发 create 邮件 */
    private fun createTask() {
        val projectInput = text(editProject)
        val branch = text(editBranch)
        val baseBranch = text(editBaseBranch)
        val description = text(editDescription)

        val json = RelayJson.buildCommand(
            action = "create",
            project = projectInput,
            branch = branch,
            baseBranch = baseBranch,
            description = description
        )

        // 任务标题：描述首行（截取），否则用项目名
        val title = description.lineSequence().firstOrNull { it.isNotBlank() }?.trim().orEmpty()
            .ifBlank { RelayJson.findProject(projectInput)?.name ?: "新任务" }

        val token = RelayTaskStore.newToken()
        RelayTaskStore.addPlaceholder(this, token, title, projectInput, branch, baseBranch)
        refreshTaskList()

        setBusy(true, "正在提交新建任务…")
        lifecycleScope.launch {
            val result = RelayMailClient.sendCommand(
                RelayConfig, json, subject = RelayTaskStore.subjectOf(token)
            )
            setBusy(false)
            when (result) {
                is MailResult.Success -> {
                    Toast.makeText(
                        this@EmailRelayActivity,
                        "任务已提交，进入页面会自动拉取最新状态",
                        Toast.LENGTH_LONG
                    ).show()
                    editDescription.text?.clear()
                    // 发完立即拉一次回执，尽早拿到真实任务 ID/状态
                    pull(showToast = false)
                }
                is MailResult.Failure -> Toast.makeText(
                    this@EmailRelayActivity, result.message, Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    private fun pull(showToast: Boolean) {
        lifecycleScope.launch {
            val result = RelaySync.pull(this@EmailRelayActivity)
            refreshTaskList()
            if (showToast) {
                when (result) {
                    is SyncResult.Success -> Toast.makeText(
                        this@EmailRelayActivity,
                        if (result.newCount > 0) "更新了 ${result.newCount} 条状态" else "暂无新状态",
                        Toast.LENGTH_SHORT
                    ).show()
                    is SyncResult.Failure -> Toast.makeText(
                        this@EmailRelayActivity, result.message, Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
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
