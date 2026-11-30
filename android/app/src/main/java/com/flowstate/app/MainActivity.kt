package com.flowstate.app

import android.app.AlertDialog
import android.app.DownloadManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.DownloadListener
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import org.json.JSONTokener
import org.json.JSONObject

class MainActivity : ComponentActivity() {
    private lateinit var webView: WebView
    private lateinit var rootLayout: FrameLayout
    private var customView: View? = null
    private var customViewCallback: WebChromeClient.CustomViewCallback? = null
    private var fileCallback: ValueCallback<Array<Uri>>? = null
    private lateinit var modelStorage: ModelStorage
    private lateinit var localAi: NativeLlama

    private val modelPicker = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        Toast.makeText(this, "Importing Gemma model…", Toast.LENGTH_SHORT).show()
        Thread {
            try {
                val imported = modelStorage.importGguf(uri)
                val loadError = localAi.loadModel(imported.file.absolutePath)
                if (loadError.isEmpty()) {
                    modelStorage.commitImportedModel()
                    runOnUiThread {
                        val sizeMb = imported.bytes / (1024.0 * 1024.0)
                        Toast.makeText(
                            this,
                            "Gemma model imported and loaded (" + String.format("%.0f", sizeMb) + " MB). FlowState AI is ready offline.",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                } else {
                    val restored = modelStorage.rollbackImportedModel()
                    val restoreError = if (restored) {
                        modelStorage.currentModel()?.let { localAi.loadModel(it.absolutePath) } ?: ""
                    } else ""
                    runOnUiThread {
                        val message = if (restored && restoreError.isEmpty()) {
                            "That file was not a compatible Gemma 3 model. Your previous model has been restored."
                        } else {
                            "Could not load this model: $loadError"
                        }
                        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
                    }
                }
            } catch (error: Exception) {
                runOnUiThread {
                    Toast.makeText(
                        this,
                        error.message ?: "Model import failed.",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }.start()
    }

    private val filePicker = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val callback = fileCallback
        fileCallback = null
        if (callback == null) return@registerForActivityResult

        val data = result.data
        val uris = if (result.resultCode == RESULT_OK && data != null) {
            val clip = data.clipData
            when {
                clip != null -> Array(clip.itemCount) { index -> clip.getItemAt(index).uri }
                data.data != null -> arrayOf(data.data!!)
                else -> null
            }
        } else null
        callback.onReceiveValue(uris)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        modelStorage = ModelStorage(filesDir, contentResolver)
        localAi = NativeLlama()
        rootLayout = FrameLayout(this)
        webView = WebView(this)
        rootLayout.addView(
            webView,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )

        val density = resources.displayMetrics.density
        fun overlayButton(label: String, bottomDp: Int, action: () -> Unit): Button {
            val button = Button(this).apply {
                text = label
                textSize = 12f
                setOnClickListener { action() }
            }
            val margin = (16 * density).toInt()
            val params = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.END
            ).apply {
                setMargins(margin, 0, margin, (bottomDp * density).toInt())
            }
            rootLayout.addView(button, params)
            return button
        }

        overlayButton("Import Gemma model", 72) {
            modelPicker.launch(arrayOf("application/octet-stream", "application/*", "*/*"))
        }
        overlayButton("FlowState AI", 16) {
            showAssistantDialog()
        }
        setContentView(rootLayout)

        webView.settings.javaScriptEnabled = true
        webView.settings.domStorageEnabled = true
        webView.settings.databaseEnabled = true
        webView.settings.allowFileAccess = false
        webView.settings.allowContentAccess = true
        webView.settings.javaScriptCanOpenWindowsAutomatically = true
        webView.settings.setSupportMultipleWindows(true)
        webView.settings.loadsImagesAutomatically = true
        webView.settings.useWideViewPort = true
        webView.settings.loadWithOverviewMode = true
        webView.settings.mediaPlaybackRequiresUserGesture = true

        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true)

        webView.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, url: String?) {
                super.onPageFinished(view, url)
                if (url?.let { Uri.parse(it).host } == "cag0123abc-debug.github.io") {
                    view.evaluateJavascript(FLOWSTATE_AI_BRIDGE, null)
                }
            }

            override fun shouldOverrideUrlLoading(
                view: WebView,
                request: WebResourceRequest
            ): Boolean {
                val uri = request.url
                val host = uri.host?.lowercase() ?: return true
                val trustedHosts = setOf(
                    "cag0123abc-debug.github.io",
                    "script.google.com",
                    "script.googleusercontent.com"
                )
                if (uri.scheme == "https" && host in trustedHosts) return false

                if (uri.scheme == "https" || uri.scheme == "http") {
                    openExternal(uri)
                }
                return true
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                if (customView != null) {
                    callback?.onCustomViewHidden()
                    return
                }
                customView = view
                customViewCallback = callback
                webView.visibility = View.GONE
                rootLayout.addView(
                    view,
                    FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                )
            }

            override fun onHideCustomView() {
                val view = customView ?: return
                rootLayout.removeView(view)
                customView = null
                customViewCallback?.onCustomViewHidden()
                customViewCallback = null
                webView.visibility = View.VISIBLE
            }

            override fun onCreateWindow(
                view: WebView?,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: android.os.Message?
            ): Boolean {
                val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
                val popupWebView = WebView(this@MainActivity)
                popupWebView.webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(
                        view: WebView,
                        request: WebResourceRequest
                    ): Boolean {
                        openExternal(request.url)
                        return true
                    }
                }
                transport.webView = popupWebView
                resultMsg.sendToTarget()
                return true
            }

            override fun onShowFileChooser(
                webView: WebView?,
                filePathCallback: ValueCallback<Array<Uri>>?,
                fileChooserParams: FileChooserParams?
            ): Boolean {
                this@MainActivity.fileCallback?.onReceiveValue(null)
                this@MainActivity.fileCallback = filePathCallback
                return try {
                    val intent = fileChooserParams?.createIntent()
                        ?: Intent(Intent.ACTION_GET_CONTENT).apply {
                            type = "*/*"
                            addCategory(Intent.CATEGORY_OPENABLE)
                        }
                    filePicker.launch(intent)
                    true
                } catch (_: Exception) {
                    this@MainActivity.fileCallback = null
                    filePathCallback?.onReceiveValue(null)
                    Toast.makeText(this@MainActivity, "Unable to open file picker", Toast.LENGTH_SHORT).show()
                    false
                }
            }
        }

        webView.setDownloadListener(DownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
            try {
                if (url.startsWith("data:")) {
                    saveDataUrl(url)
                    Toast.makeText(this, "Backup file saved to Downloads", Toast.LENGTH_SHORT).show()
                    return@DownloadListener
                }
                val fileName = URLUtil.guessFileName(url, contentDisposition, mimeType)
                val request = DownloadManager.Request(Uri.parse(url))
                request.setMimeType(mimeType)
                request.addRequestHeader("User-Agent", userAgent)
                CookieManager.getInstance().getCookie(url)?.let {
                    request.addRequestHeader("Cookie", it)
                }
                request.setTitle(fileName)
                request.setDescription("Downloading from FlowState")
                request.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                request.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)
                val manager = getSystemService(DOWNLOAD_SERVICE) as DownloadManager
                manager.enqueue(request)
                Toast.makeText(this, "Download started", Toast.LENGTH_SHORT).show()
            } catch (_: Exception) {
                Toast.makeText(this, "Download could not be started", Toast.LENGTH_LONG).show()
            }
        })

        if (savedInstanceState == null) {
            webView.loadUrl(FLOWSTATE_URL)
        } else {
            webView.restoreState(savedInstanceState)
        }

        // Restore the privately stored model automatically on later app launches.
        modelStorage.currentModel()?.let { model ->
            Thread {
                val error = localAi.loadModel(model.absolutePath)
                if (error.isEmpty()) {
                    modelStorage.commitImportedModel()
                } else {
                    val restored = modelStorage.rollbackImportedModel()
                    val restoreError = if (restored) {
                        modelStorage.currentModel()?.let { localAi.loadModel(it.absolutePath) } ?: ""
                    } else ""
                    runOnUiThread {
                        val message = if (restored && restoreError.isEmpty()) {
                            "The last model import was incompatible. Your previous model was restored."
                        } else {
                            "Saved AI model needs attention: $error"
                        }
                        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
                    }
                }
            }.start()
        }
    }

    private fun showAssistantDialog() {
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20, 8, 20, 8)
        }
        val status = TextView(this).apply {
            text = "Runs on this tablet using your imported model. Your FlowState data stays on-device."
            textSize = 13f
        }
        val answer = TextView(this).apply {
            text = "Ask about your assignments, notes, or schedule."
            textSize = 14f
            setPadding(0, 12, 0, 12)
        }
        val scroll = ScrollView(this).apply {
            addView(answer)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                (240 * resources.displayMetrics.density).toInt()
            )
        }
        val prompt = EditText(this).apply {
            hint = "Ask FlowState something…"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            minLines = 2
            maxLines = 4
        }
        val applyActionButton = Button(this).apply {
            text = "Apply change"
            visibility = View.GONE
        }
        var conversationHistory = ""
        var pendingActionJson: String? = null
        content.addView(status)
        content.addView(scroll)
        content.addView(prompt)
        content.addView(applyActionButton)

        applyActionButton.setOnClickListener {
            val actionJson = pendingActionJson ?: return@setOnClickListener
            applyActionButton.isEnabled = false
            webView.evaluateJavascript(
                "window.FlowStateNative ? window.FlowStateNative.apply(${JSONObject.quote(actionJson)}) : JSON.stringify({ok:false,error:'FlowState is still loading.'})"
            ) { encodedResult ->
                val resultText = try {
                    JSONTokener(encodedResult).nextValue() as? String ?: "{}"
                } catch (_: Exception) {
                    "{}"
                }
                val resultObject = try { JSONObject(resultText) } catch (_: Exception) { JSONObject() }
                if (resultObject.optBoolean("ok")) {
                    val message = resultObject.optString("message", "Change applied.")
                    answer.text = message
                    conversationHistory = (conversationHistory + "\nUser approved and applied: " + message).takeLast(6000)
                    pendingActionJson = null
                    applyActionButton.visibility = View.GONE
                } else {
                    answer.text = "I couldn't apply that change: " + resultObject.optString("error", "Please try again.")
                }
                applyActionButton.isEnabled = true
            }
        }

        val dialog = AlertDialog.Builder(this)
            .setTitle("FlowState AI · Offline")
            .setView(content)
            .setNegativeButton("Close", null)
            .setPositiveButton("Ask", null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val question = prompt.text.toString().trim()
                if (question.isEmpty()) {
                    prompt.error = "Enter a question"
                    return@setOnClickListener
                }
                answer.text = "Thinking…"
                pendingActionJson = null
                applyActionButton.visibility = View.GONE
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = false

                // Read a compact, on-device snapshot from the running FlowState app.
                webView.evaluateJavascript(
                    "(function(){try{return window.FlowStateNative ? window.FlowStateNative.snapshot() : (localStorage.getItem('flowstate-v3') || '{}');}catch(e){return '{}';}})()"
                ) { encodedSnapshot ->
                    val snapshot = try {
                        JSONTokener(encodedSnapshot).nextValue() as? String ?: "{}"
                    } catch (_: Exception) {
                        "{}"
                    }
                    val fullPrompt = "Current FlowState app data (JSON):\n" +
                        snapshot.take(10000) + "\n\nRecent conversation (proposals are not applied unless I approved them):\n" +
                        conversationHistory + "\n\nMy request: " + question

                    Thread {
                        val result = try {
                            localAi.generate(fullPrompt, 384)
                        } catch (error: Exception) {
                            "AI error: " + (error.message ?: "unknown error")
                        }
                        runOnUiThread {
                            if (!isFinishing && !isDestroyed) {
                                val parsed = extractJsonObject(result)
                                if (parsed != null && parsed.optString("kind") == "action") {
                                    val action = parsed.optString("action")
                                    if (action in setOf("create", "update", "complete", "delete")) {
                                        pendingActionJson = parsed.toString()
                                        answer.text = buildActionPreview(parsed)
                                        applyActionButton.visibility = View.VISIBLE
                                    } else {
                                        answer.text = "I couldn't prepare a supported FlowState change. Please rephrase that request."
                                    }
                                } else if (parsed != null && parsed.optString("kind") == "answer") {
                                    answer.text = parsed.optString("message", result)
                                } else {
                                    answer.text = result
                                }
                                conversationHistory = (conversationHistory + "\nUser: " + question + "\nAssistant: " + answer.text).takeLast(6000)
                                dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = true
                            }
                        }
                    }.start()
                }
            }
        }
        dialog.show()
    }

    private fun extractJsonObject(raw: String): JSONObject? {
        return try {
            val start = raw.indexOf('{')
            val end = raw.lastIndexOf('}')
            if (start < 0 || end <= start) null else JSONObject(raw.substring(start, end + 1))
        } catch (_: Exception) {
            null
        }
    }

    private fun buildActionPreview(action: JSONObject): String {
        val kind = action.optString("action")
        val message = action.optString("message", "Review the proposed change below.")
        return when (kind) {
            "create" -> {
                val item = action.optJSONObject("item") ?: JSONObject()
                val due = item.optString("due").takeIf { it.isNotBlank() && it != "null" }
                "Proposed change — create " + item.optString("type", "item") + ": " +
                    item.optString("title", "Untitled") + (due?.let { "\nDue: " + it } ?: "") + "\n\n" + message
            }
            "update" -> "Proposed change — update an existing FlowState item.\n\n" + message
            "complete" -> "Proposed change — mark an item complete.\n\n" + message
            "delete" -> "Proposed change — move an item to Trash.\n\n" + message
            else -> message
        }
    }

    private fun saveDataUrl(dataUrl: String) {
        val commaIndex = dataUrl.indexOf(',')
        if (commaIndex == -1) return
        val meta = dataUrl.substring(0, commaIndex)
        val dataPart = dataUrl.substring(commaIndex + 1)
        val bytes = if (meta.contains(";base64")) {
            android.util.Base64.decode(dataPart, android.util.Base64.DEFAULT)
        } else {
            Uri.decode(dataPart).toByteArray(Charsets.UTF_8)
        }
        val fileName = "flowstate-backup-" + System.currentTimeMillis() + ".json"
        try {
            val downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            if (!downloadsDir.exists()) downloadsDir.mkdirs()
            val file = java.io.File(downloadsDir, fileName)
            file.writeBytes(bytes)
        } catch (_: Exception) {
            val fallbackDir = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: filesDir
            val file = java.io.File(fallbackDir, fileName)
            file.writeBytes(bytes)
        }
    }

    private fun openExternal(uri: Uri) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, uri))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, "No app can open this link", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        webView.saveState(outState)
        super.onSaveInstanceState(outState)
    }

    @Deprecated("Deprecated in Android API")
    override fun onBackPressed() {
        if (customView != null) {
            webView.webChromeClient?.onHideCustomView()
        } else if (::webView.isInitialized && webView.canGoBack()) {
            webView.goBack()
        } else {
            super.onBackPressed()
        }
    }

    override fun onDestroy() {
        if (::webView.isInitialized) {
            webView.stopLoading()
            webView.destroy()
        }
        if (::localAi.isInitialized) {
            Thread { localAi.unload() }.start()
        }
        super.onDestroy()
    }

    companion object {
        private const val FLOWSTATE_URL =
            "https://cag0123abc-debug.github.io/FlowStateFinal/"
    }
}
