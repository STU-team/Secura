package com.stuteam.secura

import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.stuteam.secura.account.AccountStore
import com.stuteam.secura.account.Family

/** 家庭社区：创建家庭拿邀请码，或者用邀请码加入已有家庭 */
class FamilyActivity : AppCompatActivity() {

    private lateinit var store: AccountStore
    private lateinit var phone: String
    private lateinit var error: TextView
    private lateinit var roleElder: TextView
    private lateinit var roleChild: TextView

    private var role = "老人"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_family)
        store = AccountStore.get(this)

        error = findViewById(R.id.familyError)
        roleElder = findViewById(R.id.roleElder)
        roleChild = findViewById(R.id.roleChild)
        findViewById<TextView>(R.id.familyBack).setOnClickListener { finish() }

        val current = store.currentPhone()
        if (current == null) {
            showError(getString(R.string.family_need_login))
            return
        }
        phone = current

        roleElder.setOnClickListener { pickRole("老人") }
        roleChild.setOnClickListener { pickRole("子女") }
        pickRole("老人")

        findViewById<Button>(R.id.familyCreateAction).setOnClickListener { create() }
        findViewById<Button>(R.id.familyJoinAction).setOnClickListener { join() }
        findViewById<Button>(R.id.familyLeave).setOnClickListener {
            store.leaveFamily(phone)
            render()
        }
        render()
    }

    override fun onResume() {
        super.onResume()
        if (this::phone.isInitialized) render()
    }

    /** 已有家庭看家庭卡，没有就看创建与加入两张卡 */
    private fun render() {
        val family = store.familyOf(phone)
        findViewById<View>(R.id.familyHome).visibility =
            if (family == null) View.GONE else View.VISIBLE
        findViewById<View>(R.id.familyCreateCard).visibility =
            if (family == null) View.VISIBLE else View.GONE
        findViewById<View>(R.id.familyJoinCard).visibility =
            if (family == null) View.VISIBLE else View.GONE
        if (family != null) bindFamily(family)
        showError(null)
    }

    private fun bindFamily(family: Family) {
        findViewById<TextView>(R.id.familyName).text = family.name
        findViewById<TextView>(R.id.familyCode).text = family.code

        val list = findViewById<LinearLayout>(R.id.memberList)
        list.removeAllViews()
        family.members.forEach { member ->
            val row = TextView(this)
            val mine = if (member.phone == phone) "（我）" else ""
            row.text = "${member.phone}  ${member.role}$mine"
            row.setTextColor(getColor(R.color.text_primary))
            row.textSize = 17f
            row.setPadding(0, dp(10), 0, dp(10))
            list.addView(row)
        }
    }

    private fun pickRole(next: String) {
        role = next
        val selected = R.drawable.badge_ok
        val normal = R.drawable.badge_neutral
        roleElder.setBackgroundResource(if (next == "老人") selected else normal)
        roleElder.setTextColor(getColor(if (next == "老人") R.color.brand_deep else R.color.text_secondary))
        roleChild.setBackgroundResource(if (next == "子女") selected else normal)
        roleChild.setTextColor(getColor(if (next == "子女") R.color.brand_deep else R.color.text_secondary))
    }

    private fun create() {
        val name = findViewById<EditText>(R.id.familyNameInput).text.toString()
        val result = store.createFamily(phone, name, role)
        if (result != null) {
            showError(getString(result))
            return
        }
        render()
    }

    private fun join() {
        val code = findViewById<EditText>(R.id.familyCodeInput).text.toString().trim()
        if (code.length != 6) {
            showError(getString(R.string.family_error_code))
            return
        }
        val result = store.joinFamily(phone, code)
        if (result != null) {
            showError(getString(result))
            return
        }
        render()
    }

    private fun showError(text: String?) {
        error.visibility = if (text == null) View.GONE else View.VISIBLE
        error.text = text ?: ""
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
