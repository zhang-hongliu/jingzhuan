package com.example.migratable.emailrelay

import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.Switch
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.example.migratable.R

/** 邮箱配置页：所有字段可选可填，留空走默认值 */
class RelaySettingsActivity : AppCompatActivity() {

    private lateinit var editUser: EditText
    private lateinit var editPass: EditText
    private lateinit var editFrom: EditText
    private lateinit var editImapHost: EditText
    private lateinit var editImapPort: EditText
    private lateinit var switchImapSecure: Switch
    private lateinit var editSmtpHost: EditText
    private lateinit var editSmtpPort: EditText
    private lateinit var switchSmtpSecure: Switch
    private lateinit var editPollMin: EditText
    private lateinit var switchAutoPoll: Switch

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        RelayConfig.init(this)
        setContentView(R.layout.activity_relay_settings)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)

        editUser = findViewById(R.id.edit_user)
        editPass = findViewById(R.id.edit_pass)
        editFrom = findViewById(R.id.edit_from)
        editImapHost = findViewById(R.id.edit_imap_host)
        editImapPort = findViewById(R.id.edit_imap_port)
        switchImapSecure = findViewById(R.id.switch_imap_secure)
        editSmtpHost = findViewById(R.id.edit_smtp_host)
        editSmtpPort = findViewById(R.id.edit_smtp_port)
        switchSmtpSecure = findViewById(R.id.switch_smtp_secure)
        editPollMin = findViewById(R.id.edit_poll_min)
        switchAutoPoll = findViewById(R.id.switch_auto_poll)

        // 回填已有配置
        editUser.setText(RelayConfig.user)
        editPass.setText(RelayConfig.pass)
        editFrom.setText(RelayConfig.from)
        editImapHost.setText(RelayConfig.imapHost)
        editImapPort.setText(RelayConfig.imapPort.toString())
        switchImapSecure.isChecked = RelayConfig.imapSecure
        editSmtpHost.setText(RelayConfig.smtpHost)
        editSmtpPort.setText(RelayConfig.smtpPort.toString())
        switchSmtpSecure.isChecked = RelayConfig.smtpSecure
        editPollMin.setText(RelayConfig.pollMinutes.toString())
        switchAutoPoll.isChecked = RelayConfig.autoPoll

        findViewById<Button>(R.id.btn_save).setOnClickListener { save() }
    }

    private fun save() {
        RelayConfig.apply {
            user = text(editUser)
            pass = text(editPass)
            from = text(editFrom)
            imapHost = text(editImapHost).ifBlank { RelayConfig.DEFAULT_IMAP_HOST }
            imapPort = text(editImapPort).toIntOrNull() ?: RelayConfig.DEFAULT_IMAP_PORT
            imapSecure = switchImapSecure.isChecked
            smtpHost = text(editSmtpHost).ifBlank { RelayConfig.DEFAULT_SMTP_HOST }
            smtpPort = text(editSmtpPort).toIntOrNull() ?: RelayConfig.DEFAULT_SMTP_PORT
            smtpSecure = switchSmtpSecure.isChecked
            pollMinutes = text(editPollMin).toIntOrNull() ?: RelayConfig.DEFAULT_POLL_MIN
            autoPoll = switchAutoPoll.isChecked
        }
        RelayPollScheduler.sync(this)
        Toast.makeText(this, "设置已保存", Toast.LENGTH_SHORT).show()
        finish()
    }

    private fun text(e: EditText) = e.text.toString().trim()

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }
}
