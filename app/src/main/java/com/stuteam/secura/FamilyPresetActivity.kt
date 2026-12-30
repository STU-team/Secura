package com.stuteam.secura

import android.app.AlertDialog
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.stuteam.secura.usageguide.FamilyLocalPreset
import com.stuteam.secura.usageguide.LearningLocalStore

/** A-23 常用信息本机预置页：只存 SharedPreferences，可一键清除本机数据 */
class FamilyPresetActivity : AppCompatActivity() {

    private lateinit var nameInput: EditText
    private lateinit var phoneInput: EditText
    private lateinit var aliasInput: EditText
    private lateinit var addrInput: EditText

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(20))
            setBackgroundColor(0xFFF5F8F6.toInt())
        }

        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        top.addView(TextView(this).apply {
            text = "返回"
            textSize = 17f
            setTextColor(0xFF2E6B4E.toInt())
            setOnClickListener { finish() }
        }, LinearLayout.LayoutParams(dp(64), dp(44)))
        top.addView(TextView(this).apply {
            text = "常用信息"
            textSize = 22f
            gravity = Gravity.CENTER
            maxLines = 1
            setTextColor(0xFF173D2E.toInt())
        }, LinearLayout.LayoutParams(0, dp(44), 1f))
        top.addView(TextView(this).apply { text = "" }, LinearLayout.LayoutParams(dp(64), dp(44)))
        root.addView(top)

        root.addView(TextView(this).apply {
            text = "只存这台手机，不上传"
            textSize = 15f
            maxLines = 1
            setTextColor(0xFF55665C.toInt())
        }, LinearLayout.LayoutParams(-1, dp(36)))

        fun makeInput(hintText: String, input: Int = InputType.TYPE_CLASS_TEXT): EditText = EditText(this).apply {
            hint = hintText
            textSize = 17f
            isSingleLine = true
            maxLines = 1
            inputType = input
            background = rounded(0xFFFFFFFF.toInt())
            setPadding(dp(14), 0, dp(14), 0)
        }
        nameInput = makeInput("家人备注名，如：女儿")
        phoneInput = makeInput("家人电话（可不填）", InputType.TYPE_CLASS_PHONE)
        aliasInput = makeInput("住址别名，如：我们家")
        addrInput = makeInput("家庭住址")
        for (field in listOf(nameInput, phoneInput, aliasInput, addrInput)) {
            root.addView(field, LinearLayout.LayoutParams(-1, dp(56)).apply { bottomMargin = dp(12) })
        }

        val saveBtn = Button(this).apply {
            text = "保存"
            textSize = 18f
            isSingleLine = true
            setTextColor(0xFFFFFFFF.toInt())
            background = rounded(0xFF2E6B4E.toInt())
            setOnClickListener {
                LearningLocalStore.savePreset(
                    this@FamilyPresetActivity,
                    FamilyLocalPreset(
                        nameInput.text.toString().trim(),
                        phoneInput.text.toString().trim(),
                        aliasInput.text.toString().trim(),
                        addrInput.text.toString().trim()
                    )
                )
                Toast.makeText(this@FamilyPresetActivity, "已保存", Toast.LENGTH_SHORT).show()
                finish()
            }
        }
        root.addView(saveBtn, LinearLayout.LayoutParams(-1, dp(54)).apply { bottomMargin = dp(12) })

        val clearBtn = Button(this).apply {
            text = "一键清除本机数据"
            textSize = 16f
            isSingleLine = true
            setTextColor(0xFF8B2C2C.toInt())
            background = rounded(0xFFFBECEC.toInt())
            setOnClickListener {
                AlertDialog.Builder(this@FamilyPresetActivity)
                    .setTitle("清除进度和常用信息？")
                    .setPositiveButton("清除") { _, _ ->
                        LearningLocalStore.clearAllLocalData(this@FamilyPresetActivity)
                        for (f in listOf(nameInput, phoneInput, aliasInput, addrInput)) f.setText("")
                        Toast.makeText(this@FamilyPresetActivity, "已清除", Toast.LENGTH_SHORT).show()
                    }
                    .setNegativeButton("取消", null)
                    .show()
            }
        }
        root.addView(clearBtn, LinearLayout.LayoutParams(-1, dp(52)))

        setContentView(root)
        val p = LearningLocalStore.loadPreset(this)
        nameInput.setText(p.contactName)
        phoneInput.setText(p.contactPhone)
        aliasInput.setText(p.homeAlias)
        addrInput.setText(p.homeAddress)
    }

    private fun rounded(color: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(12).toFloat()
    }
}
