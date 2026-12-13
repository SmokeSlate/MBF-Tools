package org.sm0ke.mbftools

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.webkit.*
import android.widget.Button
import android.widget.Toast
import android.widget.TextView
import android.content.ClipData
import android.content.ClipboardManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.flow.first
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.isVisible

/** The player site runs without the mod loader's native bridge. */
class SupportChatActivity : ComponentActivity() {
    companion object {
        fun intent(context: Context, log: String? = null) =
            Intent(context, SupportChatActivity::class.java).putExtra("log", log)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }

    private lateinit var web: WebView
    private lateinit var progress: View
    private lateinit var failure: View
    private val session = UUID.randomUUID().toString()
    private var ready = false
    private var task: Job? = null
    private var requested: String? = null
    private data class LocalMedia(val token: String, val file: File, val mime: String)
    private val media = AtomicReference<LocalMedia?>()
    private lateinit var banner: View
    private lateinit var status: TextView
    private lateinit var cancel: Button
    private var pending: ValueCallback<Array<Uri>>? = null
    private val pick = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { selected ->
        val callback = pending ?: return@registerForActivityResult
        pending = null
        val media = selected.filter { uri ->
            uri.scheme == "content" && uri.authority != "${packageName}.fileprovider" &&
                runCatching { contentResolver.getType(uri) }.getOrNull()?.substringBefore('/') in setOf("image", "video")
        }
        if (selected.size != media.size) message(R.string.chat_file_error)
        callback.onReceiveValue(media.takeIf { it.isNotEmpty() }?.toTypedArray())
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_support_chat)
        progress = findViewById(R.id.chatProgress)
        failure = findViewById(R.id.chatFailure)
        web = findViewById(R.id.supportWeb)
        banner = findViewById(R.id.draftBanner)
        status = findViewById(R.id.draftStatus)
        cancel = findViewById(R.id.cancelDraft)
        cancel.setOnClickListener { stopTask() }
        if (savedInstanceState == null) requested = intent.getStringExtra("draft")
        intent.removeExtra("draft")
        studioNav(R.id.chatDiagnostics)
        findViewById<Button>(R.id.chatDiagnostics).apply {
            contentDescription = getString(R.string.chat_back)
            setOnClickListener { finish() }
        }
        findViewById<Button>(R.id.chatRetry).setOnClickListener { load() }
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        }
        web.webChromeClient = object : WebChromeClient() {
            override fun onShowFileChooser(view: WebView, callback: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean {
                if (pending != null || !ChatLinks.isChat(view.url.orEmpty())) return false
                pending = callback
                runCatching { pick.launch(arrayOf("image/*", "video/*")) }.onFailure {
                    pending = null
                    callback.onReceiveValue(null)
                    message(R.string.chat_file_error)
                }
                return true
            }
        }
        web.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {
                ready = false
                stopTask()
            }

            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                val url = request.url.toString()
                if (!url.startsWith(ChatLinks.CAPTURE_URL)) return null
                val local = media.get()
                if (!request.isForMainFrame && request.method == "GET" && local != null &&
                    url == ChatLinks.CAPTURE_URL + local.token && media.compareAndSet(local, null)) {
                    val stream = runCatching { local.file.inputStream() }.getOrNull()
                    if (stream != null) {
                        return WebResourceResponse(local.mime, null, 200, "OK",
                            mapOf("Cache-Control" to "no-store", "Content-Length" to local.file.length().toString()), stream)
                    }
                }
                return WebResourceResponse("text/plain", "UTF-8", 404, "Not Found", emptyMap(), null)
            }

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) =
                !request.isForMainFrame || route(request.url.toString(), request.hasGesture())

            @Deprecated("For Android 5 and 6")
            override fun shouldOverrideUrlLoading(view: WebView, url: String) = route(url, true)

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (request.isForMainFrame) failed()
            }

            @Deprecated("For Android 5 and 6")
            override fun onReceivedError(view: WebView, code: Int, description: String, url: String) = failed()

            override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
                if (request.isForMainFrame) failed()
            }

            override fun onPageFinished(view: WebView, url: String) {
                progress.isVisible = false
                if (!failure.isVisible && ChatLinks.isChat(url) && ChatLinks.isChat(view.url.orEmpty())) {
                    val version = packageManager.getPackageInfo(packageName, 0).versionName
                    view.evaluateJavascript(ChatLinks.versionScript(version) + ChatLinks.embedScript(session)) { result ->
                        ready = result == "true" && ChatLinks.isChat(view.url.orEmpty())
                        if (ready) requested?.let { begin(it) }
                    }
                    intent.removeExtra("log")
                }
            }
        }
        load()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.getStringExtra("draft")?.let {
            intent.removeExtra("draft")
            if (ready) begin(it) else {
                requested = it
                if (failure.isVisible) load()
            }
            return
        }
        val code = intent.getStringExtra("log") ?: return
        if (!failure.isVisible && ChatLinks.isChat(web.url.orEmpty())) {
            web.evaluateJavascript(ChatLinks.diagnosticDraft(code)) { result ->
                if (result != "true") copyLink(code)
            }
        } else {
            this.intent.putExtra("log",code)
            load()
        }
    }

    override fun onResume() {
        super.onResume()
        studioAvailability(intent.getBooleanExtra("duringSetup",false))
    }

    private fun route(url: String, tapped: Boolean): Boolean {
        if (ChatLinks.isChat(url)) return false
        if (!tapped) return true
        val token = ChatLinks.planToken(url)
        val staff = ChatLinks.staffToken(url)
        val locked = intent.getBooleanExtra("duringSetup",false)
        when {
            url.startsWith("mbftools://draft/$session/") -> begin(url.substringAfterLast('/'))
            staff != null -> startActivity(QuestActivity.support(this).putExtra("plan",staff).putExtra("staff",true).putExtra("duringSetup",locked))
            token != null -> startActivity(QuestActivity.support(this).putExtra("plan", token).putExtra("duringSetup",locked))
            url.startsWith("https://") -> runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                .onFailure { message(R.string.chat_unavailable) }
        }
        return true
    }

    private fun stopTask() {
        task?.cancel()
        task = null
        media.set(null)
        banner.isVisible = false
    }

    private suspend fun evaluate(script: String): String = suspendCancellableCoroutine { continuation ->
        check(ready && ChatLinks.isChat(web.url.orEmpty())) { "Reopen support chat and try again." }
        web.evaluateJavascript(script) { if (continuation.isActive) continuation.resume(it) }
    }

    private fun begin(action: String) {
        requested = null
        if (!ready || failure.isVisible || !ChatLinks.isChat(web.url.orEmpty()) || task?.isActive == true) return
        val capture = when (action) {
            "log", "diagnostic" -> null
            "screenshot" -> QuestCapture.SCREENSHOT
            "video" -> QuestCapture.VIDEO
            else -> return
        }
        banner.isVisible = true
        cancel.isVisible = capture != null
        cancel.setText(android.R.string.cancel)
        status.text = if (capture == null) "Generating and uploading your log…" else "Getting ready for your capture…"
        task = lifecycleScope.launch {
            try {
                val available = if (capture == null) "code" else "attach"
                check(evaluate("document.getElementById('editing')?.hidden && !document.getElementById('$available')?.disabled") == "true") {
                    "Finish your edit or send the current attachments first."
                }
                if (capture == null) generateLog() else captureMedia(capture)
                banner.isVisible = false
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                status.text = error.message?.take(220) ?: "Could not update your draft."
                cancel.isVisible = true
                cancel.setText(android.R.string.ok)
                AppLog.warn("SupportChat", "Draft action failed: $action")
            }
        }
    }

    private suspend fun generateLog() {
        val code = withContext(Dispatchers.IO) {
            val payload = LibraryDiagnostic.attach(applicationContext, DiagnosticsCollector.collect(applicationContext))
            DiagnosticsShareClient.upload(DebugShareHelper.currentBackendUrl(), payload).code
        }
        if (evaluate(ChatLinks.diagnosticDraft(code)) != "true") copyLink(code)
    }

    private fun copyLink(code: String) {
        (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager)
            .setPrimaryClip(ClipData.newPlainText("MBF log", "https://logs.mbf.tools/$code"))
        message(R.string.chat_log_copied)
    }

    private suspend fun captureMedia(kind: QuestCapture) {
        val reader = withContext(Dispatchers.IO) {
            runCatching { CaptureReader(applicationContext, kind) }.getOrNull()
        } ?: error("Connect wireless debugging to detect Quest captures, or choose a saved file with Attach.")
        status.text = kind.instruction
        val temp = File.createTempFile("quest-draft-", ".tmp", cacheDir)
        val token = UUID.randomUUID().toString()
        try {
            val entry = withContext(Dispatchers.IO) { reader.await(temp) }
            // Quest may suspend WebView while the player is in a game.
            lifecycle.currentStateFlow.first { it.isAtLeast(Lifecycle.State.STARTED) }
            cancel.isVisible = false
            status.text = "Attaching to your draft…"
            val local = LocalMedia(token, temp, entry.mime)
            media.set(local)
            try {
                evaluate(ChatLinks.attachCapture(token, entry.mime))
                val attached = withTimeoutOrNull(90_000) {
                    var state: String
                    do {
                        delay(200)
                        state = evaluate("window.questDraft?.key === '$token' && window.questDraft.state")
                    } while (state == "\"pending\"")
                    state == "\"attached\""
                }
                check(attached == true) { "Could not attach this capture. Choose the saved file with Attach." }
            } finally {
                media.compareAndSet(local, null)
            }
        } finally {
            temp.delete()
        }
    }

    private fun load() {
        failure.isVisible = false
        web.isVisible = true
        progress.isVisible = true
        web.loadUrl(ChatLinks.start(getString(R.string.support_chat_url), intent.getStringExtra("log")))
    }

    private fun failed() {
        ready = false
        stopTask()
        web.isVisible = false
        progress.isVisible = false
        failure.isVisible = true
    }

    private fun message(text: Int) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()

    override fun onDestroy() {
        ready = false
        stopTask()
        pending?.onReceiveValue(null)
        pending = null
        (web.parent as? ViewGroup)?.removeView(web)
        web.destroy()
        super.onDestroy()
    }
}
