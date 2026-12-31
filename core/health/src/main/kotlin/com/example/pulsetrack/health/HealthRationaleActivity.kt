package com.example.pulsetrack.health

import android.app.Activity
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

private const val PADDING_DP = 20
private const val BODY_SIZE_SP = 16f

class HealthRationaleActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val padding = (PADDING_DP * resources.displayMetrics.density).toInt()
        val content =
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(padding, padding, padding, padding)
                addView(
                    TextView(context).apply {
                        setText(R.string.health_privacy_explanation)
                        textSize = BODY_SIZE_SP
                    },
                )
                addView(
                    Button(context).apply {
                        setText(android.R.string.ok)
                        setOnClickListener { finish() }
                    },
                )
            }
        setContentView(ScrollView(this).apply { addView(content) })
    }
}
