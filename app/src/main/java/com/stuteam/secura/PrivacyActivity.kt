package com.stuteam.secura

import android.os.Bundle
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

/** 隐私说明页，文案与代码实际行为一一对应 */
class PrivacyActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_privacy)
        findViewById<TextView>(R.id.privacyBack).setOnClickListener { finish() }
    }
}
