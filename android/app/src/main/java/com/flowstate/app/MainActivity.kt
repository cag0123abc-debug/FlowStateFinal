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
                Gravity.TOP or Gravity.END
            ).apply {
                setMargins(margin, (bottomDp * density).toInt(), margin, 0)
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
                    applyActionButton.text = "Apply change"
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

        val statusPoll = object : Runnable {
            override fun run() {
                if (dialog.isShowing) {
                    status.text = "On-device AI · " + runCatching { localAi.getStatus() }.getOrDefault("Working")
                    status.postDelayed(this, 700)
                }
            }
        }

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val question = prompt.text.toString().trim()
                if (question.isEmpty()) {
                    prompt.error = "Enter a question"
                    return@setOnClickListener
                }
                answer.text = "Thinking…"
                status.text = "On-device AI · Preparing"
                status.removeCallbacks(statusPoll)
                status.post(statusPoll)
                pendingActionJson = null
                applyActionButton.visibility = View.GONE
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = false

                val contextKeywords = listOf(
                    "create", "add", "make", "new", "put", "set", "move", "change", "edit",
                    "assignment", "homework", "test", "due", "schedule", "calendar", "class",
                    "note", "summary", "update", "delete", "complete", "remind", "task", "event",
                    "project", "recording", "transcript", "school", "work", "deyc", "personal"
                )
                val needsContext = contextKeywords.any { question.contains(it, ignoreCase = true) }

                fun generateWithSnapshot(snapshot: String) {
                    val contextPart = if (needsContext) {
                        "Current FlowState app data (JSON):\n" + snapshot.take(2400) + "\n\n"
                    } else ""
                    val historyPart = if (conversationHistory.isBlank()) "" else {
                        "Recent conversation: " + conversationHistory.takeLast(800) + "\n\n"
                    }
                    val fullPrompt = contextPart + historyPart + "My request: " + question

                    Thread {
                        val result = try {
                            localAi.generate(fullPrompt, 128)
                        } catch (error: Exception) {
                            "AI error: " + (error.message ?: "unknown error")
                        }
                        runOnUiThread {
                            status.removeCallbacks(statusPoll)
                            status.text = "On-device AI · Ready"
                            if (!isFinishing && !isDestroyed) {
                                val parsed = extractJsonObject(result)
                                if (parsed != null && parsed.optString("kind") == "action") {
                                    val action = parsed.optString("action")
                                    if (action in setOf("create", "update", "complete", "delete")) {
                                        pendingActionJson = parsed.toString()
                                        answer.text = buildActionPreview(parsed)
                                        applyActionButton.text = if (action == "delete") "Confirm move to Trash" else "Apply change"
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

                if (needsContext) {
                    // Only read app data for requests that actually need it.
                    webView.evaluateJavascript(
                        "(function(){try{return window.FlowStateNative ? window.FlowStateNative.snapshot() : (localStorage.getItem('flowstate-v3') || '{}');}catch(e){return '{}';}})()"
                    ) { encodedSnapshot ->
                        val snapshot = try {
                            JSONTokener(encodedSnapshot).nextValue() as? String ?: "{}"
                        } catch (_: Exception) {
                            "{}"
                        }
                        generateWithSnapshot(snapshot)
                    }
                } else {
                    // General chat can start inference immediately without waiting on WebView.
                    generateWithSnapshot("{}")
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

        private const val FLOWSTATE_AI_BRIDGE = """
            (function () {
              if (window.FlowStateNative) return;
              const allowedTypes = ['event','homework','test','note','summary','project','bucket'];
              const allowedCategories = ['school','work','deyc','personal'];
              const dueTypes = ['event','homework','test','project'];
              const validDate = value => !value || !isNaN(Date.parse(value));
              const validRRule = value => {
                if (!value) return null;
                const pattern = /^FREQ=(DAILY|WEEKLY|MONTHLY|YEARLY)(?:;INTERVAL=([1-9][0-9]?))?(?:;BYDAY=(?:SU|MO|TU|WE|TH|FR|SA)(?:,(?:SU|MO|TU|WE|TH|FR|SA))*)?(?:;COUNT=([1-9][0-9]{0,2}))?(?:;UNTIL=(\d{4}-\d{2}-\d{2}))?$/;
                const match = String(value).match(pattern);
                if (!match || (String(value).includes('BYDAY=') && !String(value).startsWith('FREQ=WEEKLY'))) return false;
                return String(value);
              };
              window.FlowStateNative = {
                snapshot: function () {
                  try {
                    const now = new Date();
                    return JSON.stringify({
                      currentLocalDate: now.getFullYear() + '-' + String(now.getMonth()+1).padStart(2,'0') + '-' + String(now.getDate()).padStart(2,'0'),
                      currentTime: now.toLocaleTimeString(),
                      timeZone: Intl.DateTimeFormat().resolvedOptions().timeZone,
                      classes: (D.classes || []).map(c => ({id:c.id,name:c.name,icon:c.icon})),
                      lists: LISTS || [],
                      items: [
                        ...(D.items || []).filter(i => i.due).slice().sort((a,b) => new Date(a.due) - new Date(b.due)).slice(0,10),
                        ...(D.items || []).filter(i => !i.due).slice().sort((a,b) => (b.created || 0) - (a.created || 0)).slice(0,6)
                      ].map(i => ({
                        id:i.id,type:i.type,cat:i.cat,cls:i.cls,title:i.title,
                        body:(i.body || '').slice(0, (i.type === 'note' || i.type === 'summary') ? 900 : 300),
                        transcript:(i.transcript || '').slice(0, i.type === 'recording' ? 900 : 0),
                        due:i.due,priority:i.priority,done:!!i.done,list:i.list,
                        reminders:i.reminders || [],rrule:i.rrule || null,created:i.created
                      }))
                    });
                  } catch (error) { return '{}'; }
                },
                apply: function (raw) {
                  try {
                    const p = typeof raw === 'string' ? JSON.parse(raw) : raw;
                    if (!p || p.kind !== 'action') return JSON.stringify({ok:false,error:'Invalid action request.'});
                    const action = p.action;
                    if (action === 'create') {
                      const source = p.item || {};
                      const type = source.type;
                      const cat = source.cat;
                      const title = String(source.title || '').trim();
                      if (!allowedTypes.includes(type)) return JSON.stringify({ok:false,error:'That item type is not supported.'});
                      if (!allowedCategories.includes(cat)) return JSON.stringify({ok:false,error:'Choose a valid FlowState category.'});
                      if (!title || title.length > 200) return JSON.stringify({ok:false,error:'A title is required (maximum 200 characters).'});
                      let due = source.due == null || source.due === '' || source.due === 'null' ? null : String(source.due);
                      if (due && /^\d{4}-\d{2}-\d{2}$/.test(due)) due += 'T09:00';
                      if (!validDate(due)) return JSON.stringify({ok:false,error:'The due date is invalid.'});
                      if (dueTypes.includes(type) && !due) return JSON.stringify({ok:false,error:'A due date is required for this item.'});
                      const rrule = validRRule(source.rrule);
                      if (rrule === false) return JSON.stringify({ok:false,error:'That repeat pattern is not supported yet. Use a daily, weekly, monthly, or yearly interval; weekly patterns can include multiple weekdays.'});
                      const cls = cat === 'school' && source.cls ? String(source.cls) : null;
                      if (cls && !(D.classes || []).some(c => c.id === cls)) return JSON.stringify({ok:false,error:'That class could not be found. Please choose one of the classes shown in FlowState.'});
                      const item = {
                        id:uid(),type,cat,cls,title,body:String(source.body || '').slice(0,20000),
                        due,list:type === 'bucket' ? (LISTS.includes(source.list) ? source.list : LISTS[0]) : null,
                        priority:['low','normal','high'].includes(source.priority) ? source.priority : 'normal',
                        reminders:Array.isArray(source.reminders) ? source.reminders.map(Number).filter(n => Number.isInteger(n) && n > 0 && n <= 1440).slice(0,8) : [],
                        done:false,created:Date.now(),rrule,exdates:[],seriesId:null,expanded:false,lastEdited:Date.now()
                      };
                      D.items.push(item);save();sendGoogleSync('upsert',item);render();toast('Added "'+item.title+'"');
                      return JSON.stringify({ok:true,message:'Added "'+item.title+'" to '+cat+'.'});
                    }
                    const id = String(p.id || '');
                    const item = (D.items || []).find(i => i.id === id);
                    if (!item) return JSON.stringify({ok:false,error:'I could not find that item. Refresh the assistant and try again.'});
                    if (action === 'update') {
                      const fields = p.fields || {};
                      if (Object.prototype.hasOwnProperty.call(fields,'title')) {
                        const title = String(fields.title || '').trim();
                        if (!title || title.length > 200) return JSON.stringify({ok:false,error:'The updated title is invalid.'});
                        item.title = title;
                      }
                      if (Object.prototype.hasOwnProperty.call(fields,'body')) item.body = String(fields.body || '').slice(0,20000);
                      if (Object.prototype.hasOwnProperty.call(fields,'due')) {
                        const due = fields.due == null || fields.due === '' ? null : String(fields.due);
                        if (!validDate(due)) return JSON.stringify({ok:false,error:'The updated due date is invalid.'});
                        item.due = due;
                      }
                      if (Object.prototype.hasOwnProperty.call(fields,'cat')) {
                        if (!allowedCategories.includes(fields.cat)) return JSON.stringify({ok:false,error:'Choose a valid FlowState category.'});
                        item.cat = fields.cat;
                        if (item.cat !== 'school') item.cls = null;
                      }
                      if (Object.prototype.hasOwnProperty.call(fields,'cls')) {
                        const cls = fields.cls ? String(fields.cls) : null;
                        if (cls && !(D.classes || []).some(c => c.id === cls)) return JSON.stringify({ok:false,error:'That class could not be found.'});
                        item.cls = item.cat === 'school' ? cls : null;
                      }
                      if (Object.prototype.hasOwnProperty.call(fields,'priority')) {
                        if (!['low','normal','high'].includes(fields.priority)) return JSON.stringify({ok:false,error:'That priority is invalid.'});
                        item.priority = fields.priority;
                      }
                      if (Object.prototype.hasOwnProperty.call(fields,'rrule')) {
                        const rrule = validRRule(fields.rrule);
                        if (rrule === false) return JSON.stringify({ok:false,error:'That repeat pattern is not supported yet.'});
                        item.rrule = rrule;
                      }
                      if (Object.prototype.hasOwnProperty.call(fields,'list')) {
                        if (!LISTS.includes(fields.list)) return JSON.stringify({ok:false,error:'That list could not be found.'});
                        item.list = fields.list;
                      }
                      item.lastEdited = Date.now();save();sendGoogleSync('upsert',item);render();toast('Updated "'+item.title+'"');
                      return JSON.stringify({ok:true,message:'Updated "'+item.title+'".'});
                    }
                    if (action === 'complete') {
                      if (!['homework','test','bucket','project'].includes(item.type)) return JSON.stringify({ok:false,error:'This item type cannot be marked complete.'});
                      item.done = true;item.lastEdited = Date.now();save();sendGoogleSync('upsert',item);render();toast('Completed "'+item.title+'"');
                      return JSON.stringify({ok:true,message:'Marked "'+item.title+'" complete.'});
                    }
                    if (action === 'delete') {
                      const index = D.items.findIndex(i => i.id === id);
                      if (index < 0) return JSON.stringify({ok:false,error:'That item no longer exists.'});
                      const removed = D.items.splice(index,1)[0];
                      D.trash = D.trash || [];D.trash.unshift({...removed,deletedAt:Date.now()});D.trash = D.trash.slice(0,50);
                      save();sendGoogleSync('delete',null,removed.id);render();toast('Moved "'+removed.title+'" to Trash');
                      return JSON.stringify({ok:true,message:'Moved "'+removed.title+'" to Trash. You can restore it from the Trash Bin.'});
                    }
                    return JSON.stringify({ok:false,error:'Unsupported FlowState action.'});
                  } catch (error) {
                    return JSON.stringify({ok:false,error:'FlowState could not apply that change safely.'});
                  }
                }
              };
            })();
        """
    }
}
