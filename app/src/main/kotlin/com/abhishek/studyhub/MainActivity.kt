package com.abhishek.studyhub

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.speech.tts.TextToSpeech
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

class MainActivity : Activity(), TextToSpeech.OnInitListener {
    private external fun nativeEngineInfo(): String
    private external fun nativeWriteBackup(path: String, data: String): Boolean
    private external fun nativeReadBackup(path: String): String

    companion object {
        init {
            System.loadLibrary("native_hub")
        }
        private const val PICK_HTML = 101
    }

    private lateinit var root: FrameLayout
    private lateinit var homeScroll: ScrollView
    private lateinit var listLayout: LinearLayout
    private lateinit var webView: WebView
    private lateinit var fabMenu: TextView
    private var tts: TextToSpeech? = null
    private var currentFile: String = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tts = TextToSpeech(this, this)

        root = FrameLayout(this).apply { setBackgroundColor(Color.parseColor("#0F172A")) }

        homeScroll = ScrollView(this)
        listLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val p = dp(18)
            setPadding(p, dp(32), p, dp(40))
        }
        homeScroll.addView(listLayout)
        root.addView(homeScroll, matchParent())

        webView = WebView(this).apply {
            visibility = View.GONE
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                databaseEnabled = true
                allowFileAccess = true
                builtInZoomControls = true
                displayZoomControls = false
                loadWithOverviewMode = true
                useWideViewPort = true
                cacheMode = WebSettings.LOAD_DEFAULT
            }
            setLayerType(View.LAYER_TYPE_HARDWARE, null)
            addJavascriptInterface(HubBridge(), "AndroidHub")
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    restoreScroll(currentFile)
                }
            }
        }
        root.addView(webView, matchParent())

        // Compact floating control button (~0.8cm x 0.8cm)
        fabMenu = TextView(this).apply {
            text = "≡"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            gravity = Gravity.CENTER
            visibility = View.GONE
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#CC1E293B"))
                cornerRadius = dp(10).toFloat()
                setStroke(dp(1), Color.parseColor("#38BDF8"))
            }
            setOnClickListener { showControls() }
        }
        val fp = FrameLayout.LayoutParams(dp(34), dp(34)).apply {
            gravity = Gravity.TOP or Gravity.END
            setMargins(0, dp(10), dp(10), 0)
        }
        root.addView(fabMenu, fp)

        setContentView(root)
        buildHome()
    }

    private fun buildHome() {
        listLayout.removeAllViews()

        listLayout.addView(TextView(this).apply {
            text = "Abhishek StudyHub"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
            setPadding(0, 0, 0, dp(4))
        })

        listLayout.addView(TextView(this).apply {
            text = "${nativeEngineInfo()} • Hindi TTS"
            setTextColor(Color.parseColor("#38BDF8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(0, 0, 0, dp(18))
        })

        assets.list("")?.forEach { name ->
            if (name.lowercase(Locale.ROOT).endsWith(".html")) {
                addCard(name, "file:///android_asset/${Uri.encode(name)}")
            }
        }

        val extraDir = File(filesDir, "extra_html")
        extraDir.listFiles()?.forEach { f ->
            if (f.name.lowercase(Locale.ROOT).endsWith(".html")) {
                addCard("★ ${f.name}", "file://${f.absolutePath}")
            }
        }

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(16), 0, 0)
        }
        row.addView(actionBtn("+ Add HTML", "#0284C7") { pickHtmlFile() })
        row.addView(actionBtn("Save Backup", "#16A34A") { backupAll() })
        row.addView(actionBtn("Restore", "#D97706") { restoreBackupFile() })
        listLayout.addView(row)
    }

    private fun addCard(name: String, url: String) {
        val card = TextView(this).apply {
            text = name.removeSuffix(".html").replace("_", " ")
            setTextColor(Color.parseColor("#F1F5F9"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setPadding(dp(16), dp(16), dp(16), dp(16))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#1E293B"))
                cornerRadius = dp(14).toFloat()
                setStroke(dp(1), Color.parseColor("#334155"))
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(0, 0, 0, dp(12)) }
            setOnClickListener { openDoc(name, url) }
        }
        listLayout.addView(card)
    }

    private fun actionBtn(label: String, colorHex: String, onClick: () -> Unit): View {
        return TextView(this).apply {
            text = label
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(12), dp(10), dp(12))
            background = GradientDrawable().apply {
                setColor(Color.parseColor(colorHex))
                cornerRadius = dp(10).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { setMargins(dp(4), 0, dp(4), 0) }
            setOnClickListener { onClick() }
        }
    }

    private fun openDoc(name: String, url: String) {
        currentFile = name
        homeScroll.visibility = View.GONE
        webView.visibility = View.VISIBLE
        fabMenu.visibility = View.VISIBLE
        webView.loadUrl(url)
    }

    private fun showControls() {
        val opts = arrayOf("🏠 Home", "💾 Override Backup (C++ Fast Write)", "♻️ Restore Backup", "⏹ Stop TTS")
        AlertDialog.Builder(this)
            .setTitle("StudyHub Controls")
            .setItems(opts) { _, which ->
                when (which) {
                    0 -> {
                        saveScroll(currentFile)
                        webView.visibility = View.GONE
                        fabMenu.visibility = View.GONE
                        homeScroll.visibility = View.VISIBLE
                        buildHome()
                    }
                    1 -> backupAll()
                    2 -> restoreBackupFile()
                    3 -> tts?.stop()
                }
            }.show()
    }

    private fun saveScroll(key: String) {
        if (key.isEmpty()) return
        webView.evaluateJavascript("window.scrollY || 0") { value ->
            val y = value.replace("\"", "").trim().toDoubleOrNull()?.toInt() ?: 0
            getSharedPreferences("hub_scroll", MODE_PRIVATE).edit().putInt(key, y).apply()
        }
    }

    private fun restoreScroll(key: String) {
        val y = getSharedPreferences("hub_scroll", MODE_PRIVATE).getInt(key, 0)
        if (y > 0) webView.postDelayed({ webView.evaluateJavascript("window.scrollTo(0,$y)", null) }, 350)
    }

    private fun backupPath(): String {
        val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        return File(dir, "AbhishekHub_Backup.json").absolutePath
    }

    private fun backupAll() {
        webView.evaluateJavascript("JSON.stringify(localStorage)") { data ->
            val ok = nativeWriteBackup(backupPath(), data ?: "{}")
            val msg = if (ok) "Backup saved (C++): AbhishekHub_Backup.json" else "Backup failed"
            Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
        }
    }

    private fun restoreBackupFile() {
        val json = nativeReadBackup(backupPath())
        if (json.isEmpty()) {
            Toast.makeText(this, "No backup file found", Toast.LENGTH_SHORT).show()
            return
        }
        val js = "try{var o=JSON.parse($json);if(typeof o==='string')o=JSON.parse(o);for(var k in o)localStorage.setItem(k,o[k]);'OK';}catch(e){'ERR';}"
        webView.evaluateJavascript(js) { res ->
            Toast.makeText(this, "Restore: $res", Toast.LENGTH_SHORT).show()
        }
    }

    private fun pickHtmlFile() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "text/html"
        }
        startActivityForResult(i, PICK_HTML)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        super.onActivityResult(req, res, data)
        if (req == PICK_HTML && res == RESULT_OK && data?.data != null) {
            try {
                val dir = File(filesDir, "extra_html").apply { mkdirs() }
                val out = File(dir, "added_${System.currentTimeMillis()}.html")
                contentResolver.openInputStream(data.data!!)?.use { inp ->
                    FileOutputStream(out).use { fos -> inp.copyTo(fos) }
                }
                buildHome()
                Toast.makeText(this, "Added HTML successfully", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Toast.makeText(this, "Add failed: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            tts?.language = Locale("hi", "IN")
        }
    }

    inner class HubBridge {
        @JavascriptInterface
        fun speak(text: String?) {
            if (!text.isNullOrEmpty()) tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "hub_tts")
        }
        @JavascriptInterface
        fun stopSpeak() {
            tts?.stop()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (webView.visibility == View.VISIBLE) {
            saveScroll(currentFile)
            webView.visibility = View.GONE
            fabMenu.visibility = View.GONE
            homeScroll.visibility = View.VISIBLE
        } else {
            super.onBackPressed()
        }
    }

    override fun onDestroy() {
        tts?.stop()
        tts?.shutdown()
        super.onDestroy()
    }

    private fun dp(v: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()

    private fun matchParent() =
        FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
}
