package com.dilse.reply

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.*

class MainActivity : Activity() {
    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        val p = getSharedPreferences("p", 0)
        val pad = (16 * resources.displayMetrics.density).toInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad * 2, pad, pad)
        }
        fun tv(t: String, size: Float = 15f) = TextView(this).apply { text = t; textSize = size; setPadding(0, pad / 2, 0, 0) }
        val key = EditText(this).apply { hint = "Gemini API key"; setSingleLine(); setText(p.getString("key", "")) }
        val model = EditText(this).apply { setSingleLine(); setText(p.getString("model", "gemini-3.1-flash-lite")) }
        val genders = arrayOf("Ladka", "Ladki")
        val me = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, genders)
            setSelection(if (p.getString("me", "m") == "m") 0 else 1)
        }
        val ot = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, genders)
            setSelection(if (p.getString("ot", "f") == "m") 0 else 1)
        }
        val out = tv("")
        fun save() {
            p.edit().putString("key", key.text.toString().trim())
                .putString("model", model.text.toString().trim())
                .putString("me", if (me.selectedItemPosition == 0) "m" else "f")
                .putString("ot", if (ot.selectedItemPosition == 0) "m" else "f").apply()
        }
        val saveB = Button(this).apply { text = "Save"; setOnClickListener { save(); out.text = "Save ho gaya." } }
        val testB = Button(this).apply {
            text = "Test karo"
            setOnClickListener {
                save(); out.text = "Test ho raha hai..."
                Thread {
                    val r = Gemini.ask(this@MainActivity, "Test", listOf("Hii, kya kar rahe ho? 😊"))
                    runOnUiThread {
                        out.text = r.fold(
                            { l -> l.joinToString("\n\n") { x -> x.first + ": " + x.second } },
                            { e -> "Error: " + e.message }
                        )
                    }
                }.start()
            }
        }
        val accB = Button(this).apply {
            text = "Notification access kholo"
            setOnClickListener { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
        }
        listOf(
            tv("Dil Se Reply", 24f), tv("Gemini API key"), key, tv("Model"), model,
            tv("Main hoon"), me, tv("Samne wala"), ot, saveB, testB, accB, out
        ).forEach { root.addView(it) }
        setContentView(ScrollView(this).apply { addView(root) })
    }
}
