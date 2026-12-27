package com.example.pulsetrack.health

import android.app.Activity
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class HealthRationaleActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val padding = (20 * resources.displayMetrics.density).toInt()
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padding, padding, padding, padding)
            addView(TextView(context).apply {
                setText(R.string.health_privacy_explanation)
                textSize = 16f
            })
            addView(Button(context).apply {
                setText(android.R.string.ok)
                setOnClickListener { finish() }
            })
        }
        setContentView(ScrollView(this).apply { addView(content) })
    }
}
