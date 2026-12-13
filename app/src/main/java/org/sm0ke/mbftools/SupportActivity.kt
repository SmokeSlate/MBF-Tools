package org.sm0ke.mbftools

import android.app.AlertDialog
import android.app.Activity
import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.SecureRandom
import java.util.concurrent.Executors

/** Foreground-only support. The remote action list contains only openGuide. */
class SupportActivity : ComponentActivity(), Application.ActivityLifecycleCallbacks {
    private val io = Executors.newSingleThreadExecutor()
    private val timer = Handler(Looper.getMainLooper())
    private val base = DebugShareHelper.currentBackendUrl() + "/support"
    private var owner: String? = null
    private var guest: String? = null
    @Volatile private var control = false
    @Volatile private var running = false
    private var creating = false
    private var revoking = false
    private val gate = SupportSessionGate()
    private var busy = false
    private var lastFrame = 0L
    private lateinit var status: TextView
    private lateinit var chat: TextView
    private lateinit var entry: EditText
    private lateinit var controlButton: Button
    private lateinit var startButton: Button
    private lateinit var stopButton: Button
    private lateinit var continueButton: Button
    private lateinit var marker: MarkView
    private var activeActivity: Activity? = null
    private var activeMarker: MarkView? = null
    private var overlayHost: FrameLayout? = null
    private var overlay: View? = null
    private var overlayStatus: TextView? = null
    private val backgroundCheck = Runnable {
        if (activeActivity == null) endSession()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        application.registerActivityLifecycleCallbacks(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 16, 24, 16)
            setBackgroundColor(Color.rgb(0, 32, 64))
        }
        val title = TextView(this).apply { text = "Remote support (debug)"; textSize = 24f; setTextColor(Color.WHITE) }
        status = TextView(this).apply { text = "Stopped. No one can view or control this app."; setTextColor(Color.WHITE) }
        val start = Button(this).apply { text = "Start 10-minute session" }
        controlButton = Button(this).apply { text = "Allow support navigation: OFF"; isEnabled = false }
        val stop = Button(this).apply { text = "Stop and revoke"; isEnabled = false }
        val continueButton = Button(this).apply { text = "Continue in app"; isEnabled = false }
        this.continueButton = continueButton
        startButton = start
        stopButton = stop
        chat = TextView(this).apply { setTextColor(Color.WHITE); text = "Chat" }
        entry = EditText(this).apply { hint = "Message to support"; setTextColor(Color.WHITE); setHintTextColor(Color.LTGRAY) }
        val send = Button(this).apply { text = "Send message" }
        val frame = FrameLayout(this)
        marker = MarkView(this)
        frame.addView(root, FrameLayout.LayoutParams(-1, -1))
        frame.addView(marker, FrameLayout.LayoutParams(-1, -1))
        root.addView(title); root.addView(status); root.addView(start); root.addView(controlButton)
        root.addView(stop); root.addView(continueButton)
        root.addView(chat); root.addView(entry); root.addView(send)
        setContentView(frame)

        start.setOnClickListener {
            AlertDialog.Builder(this).setTitle("Share this app view?")
                .setMessage("Support can view this app's Home and setup screens, chat, and mark points for up to 10 minutes. A visible Stop button stays on shared screens. Navigation needs a separate switch. Private browser and diagnostics screens end sharing.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Start") { _, _ -> createSession(start, stop) }.show()
        }
        stop.setOnClickListener { endSession() }
        continueButton.setOnClickListener { if (running) startActivity(Intent(this, HomeActivity::class.java)) }
        controlButton.setOnClickListener {
            control = !control
            controlButton.text = if (control) "Allow support navigation: ON" else "Allow support navigation: OFF"
        }
        send.setOnClickListener {
            val text = entry.text.toString().trim()
            val id = guest
            val secret = owner
            val currentGeneration = gate.ticket()
            if (text.isNotEmpty() && running && id != null && secret != null) {
                entry.text.clear()
                io.execute {
                    if (running && gate.accepts(currentGeneration)) {
                        runCatching { post("$id/message", JSONObject().put("type", "chat").put("text", text), secret) }
                    }
                }
            }
        }
    }

    private fun createSession(start: Button, stop: Button) {
        if (creating || running || owner != null) return
        creating = true
        start.isEnabled = false
        status.text = "Creating link..."
        val newOwner = token()
        val newGuest = token()
        val currentGeneration = gate.ticket()
        io.execute {
            runCatching { post("api/create", JSONObject().put("owner", newOwner).put("guest", newGuest)) }
                .onSuccess { response -> runOnUiThread {
                    creating = false
                    if (!gate.accepts(currentGeneration)) {
                        status.text = "Session closed before link was shared. Revoking..."
                        // The activity may have been destroyed before this callback ran.
                        if (!io.isShutdown) io.execute { revoke(newGuest, newOwner) }
                        start.isEnabled = true
                        return@runOnUiThread
                    }
                    owner = newOwner; guest = newGuest; running = true
                    control = false; controlButton.isEnabled = true; stop.isEnabled = true
                    continueButton.isEnabled = true
                    status.text = "LIVE until ${java.text.DateFormat.getTimeInstance().format(java.util.Date(response.getLong("expiresAt")))}. Tap Stop to revoke."
                    val link = response.getString("url")
                    AlertDialog.Builder(this).setTitle("Support link")
                        .setMessage("Anyone with this link can view the shared app screens and chat while the session is live.\n\n$link")
                        .setPositiveButton("Copy link") { _, _ ->
                            (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("MBF support", link))
                        }.setNegativeButton("Close", null).show()
                    timer.post(poll)
                } }
                .onFailure { e -> runOnUiThread {
                    creating = false
                    start.isEnabled = true
                    if (gate.accepts(currentGeneration)) status.text = "Could not start: ${e.message}"
                } }
        }
    }

    private val poll = object : Runnable {
        override fun run() {
            val id = guest ?: return
            val secret = owner ?: return
            val currentGeneration = gate.ticket()
            if (!running) return
            if (!busy) {
                busy = true
                val frame = if (System.currentTimeMillis() - lastFrame > 3500) capture() else null
                io.execute {
                    if (!running || !gate.accepts(currentGeneration)) {
                        runOnUiThread { busy = false }
                        return@execute
                    }
                    runCatching {
                        val reply = post("$id/host", JSONObject().put("control", control), secret)
                        if (frame != null) post("$id/frame", JSONObject().put("image", frame), secret)
                        val state = get("$id/state", secret)
                        runOnUiThread {
                            if (!running || !gate.accepts(currentGeneration) || guest != id) return@runOnUiThread
                            if (frame != null) lastFrame = System.currentTimeMillis()
                            val messages = state.optJSONArray("messages")
                            val lines = mutableListOf<String>()
                            if (messages != null) for (i in 0 until messages.length()) {
                                val m = messages.getJSONObject(i)
                                if (m.optString("type") == "chat") lines.add("${m.optString("from")}: ${m.optString("text")}")
                                if (m.optString("type") == "mark") activeMarker?.setPoint(m.optDouble("x"), m.optDouble("y"))
                            }
                            chat.text = lines.takeLast(8).joinToString("\n")
                            overlayStatus?.text = "Support live • ${if (control) "control ON" else "view only"}\n${lines.lastOrNull().orEmpty()}"
                            if (control) {
                                val current = activeActivity
                                val target = when (reply.optJSONObject("command")?.optString("action")) {
                                    "openGuide" -> GuideActivity::class.java
                                    "openHome" -> HomeActivity::class.java
                                    else -> null
                                }
                                if (current != null && target != null && allowed(current)) {
                                    current.startActivity(Intent(current, target))
                                }
                            }
                        }
                    }.onFailure { e -> runOnUiThread {
                        if (running && gate.accepts(currentGeneration)) {
                            status.text = "Connection lost: ${e.message}"
                            endSession()
                        }
                    } }
                    runOnUiThread { busy = false }
                }
            }
            timer.postDelayed(this, 2500)
        }
    }

    private fun capture(): String? {
        val activity = activeActivity ?: return null
        if (!allowed(activity)) return null
        val view = activity.window.decorView.rootView
        if (view.width < 1 || view.height < 1) return null
        val width = 480
        val height = (view.height * width / view.width).coerceAtLeast(1)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.RGB_565)
        val canvas = Canvas(bitmap)
        canvas.scale(width.toFloat() / view.width, height.toFloat() / view.height)
        view.draw(canvas)
        val bytes = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, 45, bytes)
        bitmap.recycle()
        return "data:image/jpeg;base64," + Base64.encodeToString(bytes.toByteArray(), Base64.NO_WRAP)
    }

    private fun endSession() {
        if (revoking || (!running && owner == null)) return
        running = false
        revoking = true
        gate.invalidate()
        timer.removeCallbacks(poll)
        val id = guest; val secret = owner
        control = false
        controlButton.isEnabled = false
        controlButton.text = "Allow support navigation: OFF"
        removeOverlay()
        status.text = "Stopping and revoking link..."
        stopButton.isEnabled = false
        if (id != null && secret != null) io.execute {
            revoke(id, secret)
        }
    }

    private fun revoke(id: String, secret: String) {
        val result = runCatching { post("$id/revoke", JSONObject(), secret) }
        if (result.isSuccess || result.exceptionOrNull()?.message?.startsWith("HTTP 410:") == true) {
            runOnUiThread {
                if (guest == id && owner == secret) {
                    revoking = false
                    guest = null; owner = null
                }
                if (owner == null && !creating && !running) {
                    status.text = "Stopped. Link ended or server accepted revocation."
                    stopButton.isEnabled = false
                    startButton.isEnabled = true
                }
            }
        } else {
            runOnUiThread {
                if (guest == id && owner == secret) {
                    revoking = false
                    status.text = "Revocation was not confirmed. Support access expires when the host heartbeat times out (up to 30 seconds). Tap Stop to retry."
                    stopButton.isEnabled = true
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        gate.enter()
    }

    override fun onStop() {
        super.onStop()
    }

    override fun onDestroy() {
        application.unregisterActivityLifecycleCallbacks(this)
        gate.leave()
        endSession()
        timer.removeCallbacks(poll)
        timer.removeCallbacks(backgroundCheck)
        io.shutdown()
        super.onDestroy()
    }

    private fun allowed(activity: Activity): Boolean = activity is SupportActivity ||
        activity is HomeActivity || activity is GuideActivity || activity is WirelessDebugRequiredActivity

    private fun removeOverlay() {
        val child = overlay
        if (child != null) overlayHost?.removeView(child)
        overlay = null; overlayHost = null; overlayStatus = null
        activeMarker = if (activeActivity === this) marker else null
    }

    private fun attachOverlay(activity: Activity) {
        removeOverlay()
        if (activity === this) { activeMarker = marker; return }
        val host = activity.findViewById<FrameLayout>(android.R.id.content)
        val layer = FrameLayout(activity)
        val mark = MarkView(activity)
        layer.addView(mark, FrameLayout.LayoutParams(-1, -1))
        val controls = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Color.argb(230, 0, 20, 40))
        }
        val label = TextView(activity).apply {
            text = "Support live • ${if (control) "control ON" else "view only"}"
            setTextColor(Color.WHITE)
            textSize = 14f
        }
        val toggle = Button(activity).apply { text = if (control) "Control ON" else "Control OFF" }
        toggle.setOnClickListener {
            control = !control
            toggle.text = if (control) "Control ON" else "Control OFF"
            label.text = "Support live • ${if (control) "control ON" else "view only"}"
        }
        val stop = Button(activity).apply { text = "Stop support" }
        stop.setOnClickListener { endSession() }
        controls.addView(label); controls.addView(toggle); controls.addView(stop)
        layer.addView(controls, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END))
        host.addView(layer, FrameLayout.LayoutParams(-1, -1))
        overlayHost = host; overlay = layer; overlayStatus = label; activeMarker = mark
    }

    override fun onActivityResumed(activity: Activity) {
        timer.removeCallbacks(backgroundCheck)
        if (activity === this || running) {
            if (!allowed(activity)) { endSession(); return }
            activeActivity = activity
            gate.enter()
            if (running) attachOverlay(activity) else if (activity === this) activeMarker = marker
        }
    }
    override fun onActivityPaused(activity: Activity) {
        if (activeActivity === activity) {
            gate.leave()
            activeActivity = null
            removeOverlay()
            timer.postDelayed(backgroundCheck, 1500)
        }
    }
    override fun onActivityCreated(activity: Activity, state: Bundle?) {}
    override fun onActivityStarted(activity: Activity) {}
    override fun onActivityStopped(activity: Activity) {}
    override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) {}
    override fun onActivityDestroyed(activity: Activity) {}

    private fun token(): String = ByteArray(32).also { SecureRandom().nextBytes(it) }.let {
        Base64.encodeToString(it, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    }

    private fun post(path: String, body: JSONObject, secret: String? = null): JSONObject = request(path, "POST", body, secret)
    private fun get(path: String, secret: String? = null): JSONObject = request(path, "GET", null, secret)
    private fun request(path: String, method: String, body: JSONObject?, secret: String?): JSONObject {
        val connection = URL("$base/$path").openConnection() as HttpURLConnection
        try {
            connection.requestMethod = method
            connection.connectTimeout = 7000
            connection.readTimeout = 7000
            connection.setRequestProperty("Cache-Control", "no-store")
            if (secret != null) connection.setRequestProperty("Authorization", "Bearer $secret")
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            }
            val stream = if (connection.responseCode in 200..299) connection.inputStream else connection.errorStream
            val text = stream.bufferedReader().use { it.readText() }
            if (connection.responseCode !in 200..299) throw IllegalStateException("HTTP ${connection.responseCode}: $text")
            return JSONObject(text)
        } finally { connection.disconnect() }
    }

    private inner class MarkView(context: Context) : View(context) {
        private var x = -1.0
        private var y = -1.0
        private val paint = Paint(3).apply { color = Color.YELLOW; style = Paint.Style.STROKE; strokeWidth = 5f }
        fun setPoint(nx: Double, ny: Double) { x = nx; y = ny; invalidate() }
        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            if (x in 0.0..1.0 && y in 0.0..1.0) canvas.drawCircle((x * width).toFloat(), (y * height).toFloat(), 25f, paint)
        }
    }
}
