package com.hcw.app

import android.os.Bundle
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {

    private val hcwEngine = HcwEngine()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val statusText = TextView(this).apply {
            text = "Honest Chain World (HCW)\nNode Status: Ready"
            textSize = 18f
            setPadding(40, 60, 40, 40)
        }

        val checkButton = Button(this).apply {
            text = "Check HCW Network"
            setOnClickListener {
                statusText.text = hcwEngine.getNetworkInfo()
            }
        }

        val layout = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            addView(statusText)
            addView(checkButton)
        }

        setContentView(layout)
    }
}
