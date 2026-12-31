package com.sanchainoo.posphone

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.SharedPreferences
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.ProgressBar
import android.widget.TextView
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

class MainActivity : Activity() {

    private lateinit var prefs: SharedPreferences
    private lateinit var setup: View
    private lateinit var webPanel: View
    private lateinit var web: WebView
    private lateinit var progress: ProgressBar
    private lateinit var status: TextView
    private lateinit var codeField: EditText
    private lateinit var connectButton: Button
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        prefs = getSharedPreferences("pos", Context.MODE_PRIVATE)
        setup = findViewById(R.id.setup)
        webPanel = findViewById(R.id.web_panel)
        web = findViewById(R.id.web)
        progress = findViewById(R.id.progress)
        status = findViewById(R.id.status)
        codeField = findViewById(R.id.code)
        connectButton = findViewById(R.id.connect)

        codeField.setText(prefs.getString("code", ""))

        val settings = web.settings
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.cacheMode = WebSettings.LOAD_DEFAULT
        settings.builtInZoomControls = false
        settings.displayZoomControls = false
        settings.setSupportZoom(false)
        settings.allowFileAccess = false
        settings.mediaPlaybackRequiresUserGesture = false
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW

        web.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                progress.visibility = View.GONE
            }

            override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {
                if (request == null || !request.isForMainFrame) return
                progress.visibility = View.GONE
                status.text = getString(R.string.load_failed)
                showSetup()
            }
        }

        connectButton.setOnClickListener { connect() }
        findViewById<Button>(R.id.change).setOnClickListener { showSetup() }
        findViewById<Button>(R.id.reload).setOnClickListener { connect() }

        if (prefs.getString("code", "").orEmpty().isNotBlank()) connect() else showSetup()
    }

    private fun connect() {
        val typed = codeField.text.toString().trim()
        if (typed.isEmpty()) {
            status.text = getString(R.string.need_code)
            showSetup()
            return
        }
        val parts = splitCode(typed)
        if (parts == null) {
            status.text = getString(R.string.bad_code)
            showSetup()
            return
        }
        val keyboard = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        keyboard.hideSoftInputFromWindow(codeField.windowToken, 0)
        status.text = getString(R.string.checking)
        connectButton.isEnabled = false
        progress.visibility = View.VISIBLE

        val base = parts.first
        val key = parts.second
        worker.execute {
            val problem = check(base, key)
            main.post {
                connectButton.isEnabled = true
                if (problem != null) {
                    progress.visibility = View.GONE
                    status.text = problem
                    showSetup()
                    return@post
                }
                prefs.edit().putString("code", typed).apply()
                status.text = ""
                setup.visibility = View.GONE
                webPanel.visibility = View.VISIBLE
                progress.visibility = View.VISIBLE
                web.loadUrl(base + "/?key=" + key)
            }
        }
    }

    private fun splitCode(typed: String): Pair<String, String>? {
        val clean = typed.removePrefix("http://").removePrefix("https://").trim().trimEnd('/')
        val cut = clean.lastIndexOf('-')
        if (cut <= 0 || cut == clean.length - 1) return null
        val host = clean.substring(0, cut).trim()
        val key = clean.substring(cut + 1).trim()
        if (host.isEmpty() || key.isEmpty()) return null
        val base = if (host.contains(':')) "http://" + host else "http://" + host + ":8765"
        return Pair(base, key)
    }

    private fun check(base: String, key: String): String? {
        return try {
            val connection = URL(base + "/api/load").openConnection() as HttpURLConnection
            try {
                connection.requestMethod = "POST"
                connection.connectTimeout = 5000
                connection.readTimeout = 8000
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.setRequestProperty("X-Key", key)
                connection.outputStream.use { it.write("{}".toByteArray()) }
                when (connection.responseCode) {
                    200 -> null
                    403 -> getString(R.string.wrong_key)
                    else -> getString(R.string.server_problem)
                }
            } finally {
                connection.disconnect()
            }
        } catch (error: IOException) {
            getString(R.string.no_server)
        } catch (error: Exception) {
            getString(R.string.no_server)
        }
    }

    private fun showSetup() {
        webPanel.visibility = View.GONE
        setup.visibility = View.VISIBLE
        progress.visibility = View.GONE
    }

    override fun onBackPressed() {
        if (webPanel.visibility == View.VISIBLE) {
            if (web.canGoBack()) {
                web.goBack()
                return
            }
            AlertDialog.Builder(this)
                .setMessage(R.string.leave)
                .setNegativeButton(R.string.stay, null)
                .setPositiveButton(R.string.leave_yes) { _, _ -> finish() }
                .show()
            return
        }
        super.onBackPressed()
    }

    override fun onDestroy() {
        worker.shutdownNow()
        web.destroy()
        super.onDestroy()
    }
}
