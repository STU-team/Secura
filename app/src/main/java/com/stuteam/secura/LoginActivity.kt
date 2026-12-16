package com.stuteam.secura

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.stuteam.secura.account.AccountStore

/** 登录与注册：验证码登录、密码登录、密码注册三态共用一页 */
class LoginActivity : AppCompatActivity() {

    private enum class Mode { CODE, PASSWORD, REGISTER }

    private lateinit var store: AccountStore
    private lateinit var title: TextView
    private lateinit var phone: EditText
    private lateinit var codeRow: View
    private lateinit var code: EditText
    private lateinit var sendCode: Button
    private lateinit var pwd: EditText
    private lateinit var action: Button
    private lateinit var error: TextView
    private lateinit var linkMode: TextView
    private lateinit var linkRegister: TextView

    private var mode = Mode.CODE
    private val handler = Handler(Looper.getMainLooper())
    private var countdown = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_login)
        store = AccountStore.get(this)

        title = findViewById(R.id.loginTitle)
        phone = findViewById(R.id.phoneInput)
        codeRow = findViewById(R.id.codeRow)
        code = findViewById(R.id.codeInput)
        sendCode = findViewById(R.id.sendCode)
        pwd = findViewById(R.id.pwdInput)
        action = findViewById(R.id.loginAction)
        error = findViewById(R.id.loginError)
        linkMode = findViewById(R.id.linkMode)
        linkRegister = findViewById(R.id.linkRegister)

        findViewById<TextView>(R.id.loginBack).setOnClickListener { finish() }
        findViewById<TextView>(R.id.debugCodeHint).visibility =
            if (BuildConfig.DEBUG) View.VISIBLE else View.GONE

        sendCode.setOnClickListener { sendCode() }
        action.setOnClickListener { submit() }
        linkMode.setOnClickListener {
            mode = if (mode == Mode.CODE) Mode.PASSWORD else Mode.CODE
            render()
        }
        linkRegister.setOnClickListener {
            mode = if (mode == Mode.REGISTER) Mode.PASSWORD else Mode.REGISTER
            render()
        }

        mode = if (intent.getBooleanExtra(EXTRA_REGISTER, false)) Mode.REGISTER else Mode.CODE
        render()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    /** 三种模式只改可见性和文案，控件就这一套 */
    private fun render() {
        val registering = mode == Mode.REGISTER
        title.setText(if (registering) R.string.login_register_title else R.string.login_title)
        codeRow.visibility = if (mode == Mode.PASSWORD) View.GONE else View.VISIBLE
        pwd.visibility = if (mode == Mode.CODE) View.GONE else View.VISIBLE
        code.visibility = codeRow.visibility
        action.setText(if (registering) R.string.login_action_register else R.string.login_action)
        linkMode.visibility = if (registering) View.GONE else View.VISIBLE
        linkMode.setText(
            if (mode == Mode.CODE) R.string.login_mode_password else R.string.login_mode_code
        )
        linkRegister.setText(
            if (registering) R.string.login_switch_login else R.string.login_switch_register
        )
        showError(null)
    }

    private fun sendCode() {
        if (!store.sendCode(phone.text.toString().trim())) {
            showError(getString(R.string.login_error_phone))
            return
        }
        toast(getString(R.string.login_code_sent))
        countdown = 60
        tick()
    }

    /** 倒计时期间按钮不可点，避免重复发码 */
    private fun tick() {
        if (countdown <= 0) {
            sendCode.isEnabled = true
            sendCode.setText(R.string.login_send_code)
            return
        }
        sendCode.isEnabled = false
        sendCode.text = getString(R.string.login_resend, countdown)
        countdown--
        handler.postDelayed({ tick() }, 1000)
    }

    private fun submit() {
        val number = phone.text.toString().trim()
        val result = when (mode) {
            Mode.CODE -> store.loginByCode(number, code.text.toString().trim())
            Mode.PASSWORD -> store.loginByPassword(number, pwd.text.toString())
            Mode.REGISTER -> store.register(number, code.text.toString().trim(), pwd.text.toString())
        }
        if (result != null) {
            showError(getString(result))
            return
        }
        finish()
    }

    private fun showError(text: String?) {
        error.visibility = if (text == null) View.GONE else View.VISIBLE
        error.text = text ?: ""
    }

    private fun toast(text: String) {
        android.widget.Toast.makeText(this, text, android.widget.Toast.LENGTH_SHORT).show()
    }

    private companion object {
        const val EXTRA_REGISTER = "register"
    }
}


