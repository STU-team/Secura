package com.stuteam.secura

import android.os.Bundle
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // A-1 阶段仅占位，后续替换为首页布局
        setContentView(TextView(this).apply {
            text = getString(R.string.app_name)
            textSize = 28f
        })
    }
}
