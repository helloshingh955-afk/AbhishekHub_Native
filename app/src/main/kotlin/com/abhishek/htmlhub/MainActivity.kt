package com.abhishek.htmlhub

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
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
import java.util.UUID

class MainActivity : Activity(), TextToSpeech.OnInitListener {
    private external fun nativeEngineInfo(): String
    private external fun nativeWriteBackup(path: String, data: String): Boolean
    private external fun nativeReadBackup(path: String): String

    companion object {
        init { System.loadLibrary("native_hub") }
        private const val PICK_HTML = 101
        private const val FILE_CHOOSER = 102
    }

    private lateinit var root: FrameLayout
    private lateinit var homeScroll: ScrollView
    private lateinit var listLayout: LinearLayout
    private lateinit var webView: WebView
    private lateinit var fabMenu: TextView
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var currentFile = ""
    private var filePathCallback: ValueCallback<Array<Uri>>? = null

    @SuppressLint("ClickableViewAccessibility", "SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tts = TextToSpeech(this, this)

        root = FrameLayout(this).apply { setBackgroundColor(Color.parseColor("#0F172A")) }

        // Home Dashboard
        homeScroll = ScrollView(this)
        listLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val p = dp(18)
            setPadding(p, dp(32), p, dp(40))
        }
        homeScroll.addView(listLayout)
        root.addView(homeScroll, matchParent())

        // Super-fast Hardware-Accelerated WebView
        webView = WebView(this).apply {
            visibility = View.GONE
            WebView.setWebContentsDebuggingEnabled(false)
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                databaseEnabled = true
                allowFileAccess = true
                allowContentAccess = true
                setSupportMultipleWindows(true)
                javaScriptCanOpenWindowsAutomatically = true
                builtInZoomControls = true
                displayZoomControls = false
                loadWithOverviewMode = true
                useWideViewPort = true
                cacheMode = WebSettings.LOAD_DEFAULT
                mediaPlaybackRequiresUserGesture = false
            }
            setLayerType(View.LAYER_TYPE_HARDWARE, null)
            addJavascriptInterface(HubBridge(), "AndroidHub")

            // Keep ALL links & Google Search INSIDE the app
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                    val url = request?.url?.toString() ?: return false
                    view?.loadUrl(url)
                    return true
                }
                override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                    super.onPageStarted(view, url, favicon)
                    injectTtsPolyfill(view)
                }
                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    injectTtsPolyfill(view)
                    restoreScroll(currentFile)
                }
            }

            // Enable <input type="file"> (photo/JSON upload) + popup links inside app
            webChromeClient = object : WebChromeClient() {
                override fun onShowFileChooser(
                    webView: WebView?,
                    callback: ValueCallback<Array<Uri>>?,
                    params: FileChooserParams?
                ): Boolean {
                    filePathCallback?.onReceiveValue(null)
                    filePathCallback = callback
                    return try {
                        val intent = params?.createIntent() ?: Intent(Intent.ACTION_GET_CONTENT).apply {
                            addCategory(Intent.CATEGORY_OPENABLE)
                            type = "*/*"
                        }
                        startActivityForResult(intent, FILE_CHOOSER)
                        true
                    } catch (e: Exception) {
                        filePathCallback = null
                        false
                    }
                }
                override fun onCreateWindow(
                    view: WebView?, isDialog: Boolean, isUserGesture: Boolean, resultMsg: android.os.Message?
                ): Boolean {
                    val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
                    val temp = WebView(this@MainActivity)
                    temp.webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(v: WebView?, req: WebResourceRequest?): Boolean {
                            val u = req?.url?.toString() ?: return false
                            this@MainActivity.webView.loadUrl(u)
                            return true
                        }
                    }
                    transport.webView = temp
                    resultMsg.sendToTarget()
                    return true
                }
            }
        }
        root.addView(webView, matchParent())

        // Draggable compact floating button (starts at right-center edge so it NEVER blocks top/bottom buttons)
        fabMenu = TextView(this).apply {
            text = "≡"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            gravity = Gravity.CENTER
            visibility = View.GONE
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#B31E293B"))
                cornerRadius = dp(18).toFloat()
                setStroke(dp(1), Color.parseColor("#38BDF8"))
            }
            var dX = 0f; var dY = 0f; var startX = 0f; var startY = 0f
            setOnTouchListener { v, e ->
                when (e.action) {
                    MotionEvent.ACTION_DOWN -> {
                        dX = v.x - e.rawX; dY = v.y - e.rawY
                        startX = e.rawX; startY = e.rawY
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        v.x = (e.rawX + dX).coerceIn(0f, (root.width - v.width).toFloat())
                        v.y = (e.rawY + dY).coerceIn(0f, (root.height - v.height).toFloat())
                        true
                    }
                    MotionEvent.ACTION_UP -> {
                        if (Math.abs(e.rawX - startX) < 15 && Math.abs(e.rawY - startY) < 15) {
                            showControls()
                        }
                        true
                    }
                    else -> false
                }
            }
        }
        val fp = FrameLayout.LayoutParams(dp(36), dp(36)).apply {
            gravity = Gravity.CENTER_VERTICAL or Gravity.END
            setMargins(0, 0, dp(6), 0)
        }
        root.addView(fabMenu, fp)

        setContentView(root)
        buildHome()
    }

    // Bridge window.speechSynthesis directly to Android Native TTS (Hindi hi-IN)
    private fun injectTtsPolyfill(view: WebView?) {
        val js = """
            (function(){
              if(window.__androidTtsPatched) return;
              window.__androidTtsPatched = true;
              window.SpeechSynthesisUtterance = function(text){
                this.text = text || '';
                this.lang = 'hi-IN';
                this.rate = 1.0;
                this.pitch = 1.0;
                this.volume = 1.0;
                this.voice = null;
                this.onstart = null;
                this.onend = null;
                this.onerror = null;
              };
              window.__activeUtt = null;
              window.__ttsCallback = function(ev){
                var u = window.__activeUtt;
                if(!u) return;
                if(ev === 'start' && u.onstart) u.onstart({});
                if(ev === 'end' && u.onend) u.onend({});
                if(ev === 'error' && u.onerror) u.onerror({});
              };
              window.speechSynthesis = {
                speaking: false,
                pending: false,
                paused: false,
                getVoices: function(){
                  return [{ name: 'Hindi (India) Native', lang: 'hi-IN', localService: true, default: true, voiceURI: 'hi-IN' }];
                },
                speak: function(u){
                  window.__activeUtt = u;
                  this.speaking = true;
                  window.AndroidHub.speakEx(String(u.text || ''), Number(u.rate || 1.0), Number(u.pitch || 1.0));
                },
                cancel: function(){
                  this.speaking = false;
                  window.AndroidHub.stopSpeak();
                },
                pause: function(){ window.AndroidHub.stopSpeak(); },
                resume: function(){},
                addEventListener: function(){},
                removeEventListener: function(){}
              };
            })();
        """.trimIndent()
        view?.evaluateJavascript(js, null)
    }

    private fun buildHome() {
        listLayout.removeAllViews()
        listLayout.addView(TextView(this).apply {
            text = "HTML Reader Hub"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
            setPadding(0, 0, 0, dp(4))
        })
        listLayout.addView(TextView(this).apply {
            text = "${nativeEngineInfo()} • Native Hindi TTS"
            setTextColor(Color.parseColor("#38BDF8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(0, 0, 0, dp(18))
        })
        assets.list("")?.forEach { name ->
            if (name.lowercase(Locale.ROOT).endsWith(".html")) {
                addCard(name, "file:///android_asset/${Uri.encode(name)}")
            }
        }
        File(filesDir, "extra_html").listFiles()?.forEach { f ->
            if (f.name.lowercase(Locale.ROOT).endsWith(".html")) {
                addCard("★ ${f.name}", "file://${f.absolutePath}", f)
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

    private fun addCard(name: String, url: String, removableFile: File? = null) {
        listLayout.addView(TextView(this).apply {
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
            setOnLongClickListener {
                if (removableFile == null) {
                    Toast.makeText(this@MainActivity, "Built-in file delete nahi ho sakti", Toast.LENGTH_SHORT).show()
                } else {
                    AlertDialog.Builder(this@MainActivity)
                        .setTitle("Delete HTML?")
                        .setMessage("${name.removeSuffix(".html")} ko app se hatana chahte hain?")
                        .setPositiveButton("Delete") { _, _ ->
                            val deleted = removableFile.delete()
                            getSharedPreferences("hub_scroll", MODE_PRIVATE).edit().remove(name).apply()
                            if (currentFile == name) currentFile = ""
                            buildHome()
                            Toast.makeText(
                                this@MainActivity,
                                if (deleted) "Deleted" else "Delete failed",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                        .setNegativeButton("Cancel", null)
                        .show()
                }
                true
            }
        })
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
        val opts = arrayOf("🏠 Home", "⬅ Back Page", "💾 Save Backup (C++)", "♻️ Restore Backup", "⏹ Stop TTS")
        AlertDialog.Builder(this)
            .setTitle("HTML Reader Hub")
            .setItems(opts) { _, which ->
                when (which) {
                    0 -> {
                        saveScroll(currentFile)
                        webView.visibility = View.GONE
                        fabMenu.visibility = View.GONE
                        homeScroll.visibility = View.VISIBLE
                        buildHome()
                    }
                    1 -> if (webView.canGoBack()) webView.goBack()
                    2 -> backupAll()
                    3 -> restoreBackupFile()
                    4 -> tts?.stop()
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

    private fun backupPath() = File(
        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
        "AbhishekHub_Backup.json"
    ).absolutePath

    private fun backupAll() {
        webView.evaluateJavascript("JSON.stringify(localStorage)") { data ->
            val ok = nativeWriteBackup(backupPath(), data ?: "{}")
            Toast.makeText(this, if (ok) "Backup saved (C++)" else "Backup failed", Toast.LENGTH_SHORT).show()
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
        if (req == FILE_CHOOSER) {
            val result = if (res == RESULT_OK && data?.data != null) arrayOf(data.data!!) else null
            filePathCallback?.onReceiveValue(result)
            filePathCallback = null
            return
        }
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
            ttsReady = true
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) {
                    runOnUiThread { webView.evaluateJavascript("window.__ttsCallback && window.__ttsCallback('start')", null) }
                }
                override fun onDone(id: String?) {
                    runOnUiThread { webView.evaluateJavascript("window.__ttsCallback && window.__ttsCallback('end')", null) }
                }
                @Deprecated("Deprecated in Java")
                override fun onError(id: String?) {
                    runOnUiThread { webView.evaluateJavascript("window.__ttsCallback && window.__ttsCallback('error')", null) }
                }
            })
        }
    }

    inner class HubBridge {
        @JavascriptInterface
        fun speak(text: String?) {
            speakEx(text ?: "", 1.0f, 1.0f)
        }
        @JavascriptInterface
        fun speakEx(text: String, rate: Float, pitch: Float) {
            if (!ttsReady || text.isEmpty()) return
            runOnUiThread {
                tts?.setSpeechRate(rate.coerceIn(0.5f, 2.5f))
                tts?.setPitch(pitch.coerceIn(0.5f, 2.0f))
                tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, UUID.randomUUID().toString())
            }
        }
        @JavascriptInterface
        fun stopSpeak() {
            runOnUiThread { tts?.stop() }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (webView.visibility == View.VISIBLE) {
            if (webView.canGoBack()) {
                webView.goBack()
            } else {
                saveScroll(currentFile)
                webView.visibility = View.GONE
                fabMenu.visibility = View.GONE
                homeScroll.visibility = View.VISIBLE
            }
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
