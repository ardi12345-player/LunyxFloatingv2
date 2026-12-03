package com.lunyx.floating

import android.app.*
import android.content.*
import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.IBinder
import android.provider.MediaStore
import android.view.*
import android.webkit.*
import android.widget.*
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

class FloatingService : Service() {
    companion object {
        const val ACTION_QUICK_SHOW = "com.lunyx.floating.ACTION_QUICK_SHOW"
    }
    private lateinit var wm: WindowManager
    private var bubble: FrameLayout? = null
    private var indicatorDot: TextView? = null
    private var bubbleParams: WindowManager.LayoutParams? = null
    private var captureInProgress = false
    private val idleHandler = android.os.Handler(mainLooper)
    private val idleRunnable = Runnable { if (panel == null) bubble?.animate()?.alpha(0.22f)?.setDuration(220)?.start() }
    private var panel: View? = null
    private var browserView: WebView? = null
    private var drawingView: DrawCanvasView? = null
    private var panelParams: WindowManager.LayoutParams? = null
    private var googleQueryInput: EditText? = null
    private var browserAddressInput: EditText? = null
    private var aiPromptInput: EditText? = null
    private var aiSendButton: Button? = null
    private var translateInput: EditText? = null
    private var translateRunButton: Button? = null
    private val screenResultReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                ScreenCropActivity.ACTION_OCR_RESULT -> {
                    captureInProgress = false; updatePrivacyIndicator()
                    val target = intent.getStringExtra(ScreenCropActivity.EXTRA_TARGET) ?: "Google"
                    val text = intent.getStringExtra(ScreenCropActivity.EXTRA_OCR_TEXT).orEmpty()
                    bubble?.visibility = View.VISIBLE
                    if (text.isNotBlank()) {
                        showPanel(target)
                        panel?.postDelayed({ applyScreenText(target, text) }, 180L)
                    }
                }
                ScreenCropActivity.ACTION_CAPTURE_CANCELLED -> {
                    captureInProgress = false; updatePrivacyIndicator()
                    bubble?.visibility = View.VISIBLE
                }
                ACTION_QUICK_SHOW -> quickShow()
            }
        }
    }
    private val worker = Executors.newSingleThreadExecutor()
    private val prefs by lazy { getSharedPreferences("lunyx_local", MODE_PRIVATE) }
    private val purple = Color.rgb(124, 92, 255)
    private val bg = Color.rgb(17, 21, 38)
    private val white = Color.WHITE
    private val tabs = listOf("Google", "AI", "Translate", "Offline", "Tools", "Browser", "Gallery", "OCR", "Draw", "Saved", "Bubble", "Privasi")

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        createChannel()
        startForeground(71, buildNotification())
        val filter = IntentFilter().apply {
            addAction(ScreenCropActivity.ACTION_OCR_RESULT)
            addAction(ScreenCropActivity.ACTION_CAPTURE_CANCELLED)
            addAction(ACTION_QUICK_SHOW)
        }
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(screenResultReceiver, filter, Context.RECEIVER_NOT_EXPORTED) else registerReceiver(screenResultReceiver, filter)
        showBubble()
        updatePrivacyIndicator()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel("lunyx_float", "Floating controls", NotificationManager.IMPORTANCE_LOW))
    }

    // Builds the foreground notification. Respects "Hide Notification Content":
    // when active, the lock screen shows no preview text (VISIBILITY_SECRET)
    // and the detail text is replaced with a generic placeholder.
    private fun buildNotification(): Notification {
        val restoreIntent = PendingIntent.getBroadcast(
            this, 0, Intent(ACTION_QUICK_SHOW).setPackage(packageName),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val hideContent = prefs.getBoolean("privacy_hide_notif", false)
        val builder = Notification.Builder(this, "lunyx_float")
            .setContentTitle("Lunyx Floating aktif")
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentText(if (hideContent) "Ketuk untuk kontrol" else "Ketuk bubble untuk membuka tools")
            .setVisibility(if (hideContent) Notification.VISIBILITY_SECRET else Notification.VISIBILITY_PUBLIC)
            .addAction(0, "Tampilkan Lunyx", restoreIntent)
        return builder.build()
    }

    private fun refreshNotification() {
        try { getSystemService(NotificationManager::class.java).notify(71, buildNotification()) } catch (_: Exception) { }
    }

    private fun overlayParams(width: Int, height: Int): WindowManager.LayoutParams = WindowManager.LayoutParams(
        width, height,
        if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        PixelFormat.TRANSLUCENT
    ).apply { gravity = Gravity.TOP or Gravity.START; x = dp(18); y = dp(220) }

    private fun showBubble() {
        if (bubble != null) return
        val color = prefs.getInt("bubble_color", purple)
        val size = prefs.getInt("bubble_size", 56).coerceIn(44, 76)
        val alpha = prefs.getInt("bubble_alpha", 100).coerceIn(30, 100)
        val container = FrameLayout(this)
        val circle = TextView(this).apply {
            text = prefs.getString("bubble_label", "L") ?: "L"
            textSize = 22f; gravity = Gravity.CENTER; setTextColor(white)
            typeface = Typeface.DEFAULT_BOLD; elevation = dp(8).toFloat(); this.alpha = alpha / 100f
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(color); setStroke(dp(2), white) }
        }
        container.addView(circle, FrameLayout.LayoutParams(dp(size), dp(size)))
        val dot = TextView(this).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xFF2ECC71.toInt()) }
        }
        container.addView(dot, FrameLayout.LayoutParams(dp(12), dp(12), Gravity.TOP or Gravity.END))
        indicatorDot = dot
        val p = overlayParams(dp(size), dp(size))
        container.setOnTouchListener(object : View.OnTouchListener {
            var sx = 0f; var sy = 0f; var ox = 0; var oy = 0; var moved = false
            val lpHandler = android.os.Handler(mainLooper)
            val longPress = Runnable { if (!moved) quickHide() }
            override fun onTouch(v: View, e: MotionEvent): Boolean {
                cancelAutoHideFade()
                when (e.action) {
                    MotionEvent.ACTION_DOWN -> { sx=e.rawX; sy=e.rawY; ox=p.x; oy=p.y; moved=false; lpHandler.postDelayed(longPress, 550); return true }
                    MotionEvent.ACTION_MOVE -> {
                        val dx=(e.rawX-sx).toInt(); val dy=(e.rawY-sy).toInt()
                        if (kotlin.math.abs(dx)+kotlin.math.abs(dy)>dp(7)) { moved=true; lpHandler.removeCallbacks(longPress) }
                        p.x=ox+dx; p.y=oy+dy
                        try { wm.updateViewLayout(container,p) } catch (_: Exception) {}
                        return true
                    }
                    MotionEvent.ACTION_UP -> {
                        lpHandler.removeCallbacks(longPress)
                        container.alpha = 1f
                        if (!moved) { if(panel==null) showPanel() else closePanel() }
                        scheduleAutoHide()
                        return true
                    }
                }
                return false
            }
        })
        wm.addView(container,p); bubble=container; bubbleParams=p
        updatePrivacyIndicator()
        scheduleAutoHide()
    }

    // --- Privacy Mode -------------------------------------------------

    private fun privacyModeOn() = prefs.getBoolean("privacy_mode", false)
    private fun autoHideOn() = prefs.getBoolean("privacy_autohide", false)
    private fun autoHideDelayMs() = (prefs.getInt("privacy_autohide_delay", 15).coerceIn(5, 60)) * 1000L
    private fun stopCaptureOn() = prefs.getBoolean("privacy_stop_capture", false)
    private fun captureBlocked() = privacyModeOn() && stopCaptureOn()

    private fun scheduleAutoHide() {
        idleHandler.removeCallbacks(idleRunnable)
        if (privacyModeOn() && autoHideOn() && panel == null) idleHandler.postDelayed(idleRunnable, autoHideDelayMs())
    }

    private fun cancelAutoHideFade() {
        idleHandler.removeCallbacks(idleRunnable)
        bubble?.alpha = 1f
    }

    // Quick Hide: fully hides bubble and panel. Only way back in is the
    // "Tampilkan Lunyx" action on the persistent notification, so the user
    // never loses access to the overlay even while it's hidden.
    private fun quickHide() {
        closePanel()
        bubble?.visibility = View.GONE
        idleHandler.removeCallbacks(idleRunnable)
    }

    private fun quickShow() {
        bubble?.visibility = View.VISIBLE
        bubble?.alpha = 1f
        scheduleAutoHide()
    }

    // Privacy Indicator: green = floating active (normal), yellow = privacy
    // mode on, red = screen capture currently running.
    private fun updatePrivacyIndicator() {
        val dot = indicatorDot ?: return
        val color = when {
            captureInProgress -> 0xFFE74C3C.toInt()
            privacyModeOn() -> 0xFFF1C40F.toInt()
            else -> 0xFF2ECC71.toInt()
        }
        dot.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(color) }
    }

    private fun showPanel(initialTab: String = "Tools") {
        if (panel != null) return
        val root = LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(dp(11),dp(8),dp(11),dp(10)); background=rounded(bg,dp(18)); elevation=dp(16).toFloat() }
        val head = LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL; gravity=Gravity.CENTER_VERTICAL }
        val dragTitle = label("LUNYX FLOATING  ·  DRAG", 13f, white, true)
        dragTitle.setOnTouchListener(panelDragTouch())
        head.addView(dragTitle,LinearLayout.LayoutParams(0,dp(42),1f))
        head.addView(Button(this).apply { text="×"; textSize=20f; setTextColor(white); setBackgroundColor(Color.TRANSPARENT); setOnClickListener { closePanel() } },LinearLayout.LayoutParams(dp(42),dp(42)))
        root.addView(head)
        val content=FrameLayout(this)
        root.addView(content,LinearLayout.LayoutParams(-1,0,1f))
        val tabsRow=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL; gravity=Gravity.CENTER_VERTICAL }
        tabs.forEach { name ->
            tabsRow.addView(Button(this).apply {
                text=name; textSize=9f; isAllCaps=false; setTextColor(white); setPadding(dp(4),0,dp(4),0)
                setBackgroundTintList(android.content.res.ColorStateList.valueOf(purple))
                setOnClickListener { render(name,content) }
            },LinearLayout.LayoutParams(dp(76),dp(40)))
        }
        root.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled=false; addView(tabsRow) })
        val resizeBar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.END or Gravity.CENTER_VERTICAL }
        resizeBar.addView(label("TARIK ↘ UNTUK UBAH UKURAN", 10f, 0xFFB9BED2.toInt()).apply {
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            setOnTouchListener(panelResizeTouch())
        }, LinearLayout.LayoutParams(-1, dp(30)))
        root.addView(resizeBar)
        val screenWidth = resources.displayMetrics.widthPixels
        val screenHeight = resources.displayMetrics.heightPixels
        val panelWidth = minOf(dp(380), screenWidth - dp(16)).coerceAtLeast(dp(280))
        val panelHeight = minOf(dp(560), screenHeight - dp(100)).coerceAtLeast(dp(360))
        val params=overlayParams(panelWidth,panelHeight).apply {
            flags=WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
            softInputMode=WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
            x=dp(8); y=dp(70)
        }
        wm.addView(root,params); panel=root; panelParams=params
        cancelAutoHideFade()
        render(initialTab,content)
    }

    private fun render(which:String, frame:FrameLayout) {
        browserView?.let {
            (it.parent as? android.view.ViewGroup)?.removeView(it)
            try { it.stopLoading(); it.destroy() } catch (_: Exception) { }
        }
        browserView=null
        drawingView=null
        frame.removeAllViews()
        when(which) {
            "Google" -> googleUi(frame)
            "AI" -> aiAssistantUi(frame)
            "Translate" -> translateUi(frame)
            "Offline" -> offlineUi(frame)
            "Browser" -> browserUi(frame)
            "Gallery" -> galleryUi(frame)
            "OCR" -> ocrUi(frame)
            "Draw" -> drawUi(frame)
            "Saved" -> savedUi(frame)
            "Bubble" -> bubbleUi(frame)
            "Privasi" -> privacyUi(frame)
            else -> toolsUi(frame)
        }
    }

    private fun web(frame:FrameLayout,url:String) {
        val wv=WebView(this).apply {
            setBackgroundColor(Color.WHITE); settings.javaScriptEnabled=true; settings.domStorageEnabled=true
            settings.loadsImagesAutomatically=true; settings.javaScriptCanOpenWindowsAutomatically=false
            webViewClient=object:WebViewClient(){ override fun onPageFinished(view:WebView, page:String) { rememberHistory(page,view.title ?: page) } }
            loadUrl(url)
        }
        browserView=wv; frame.addView(wv,FrameLayout.LayoutParams(-1,-1))
    }

    private fun googleUi(frame: FrameLayout) {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(4), dp(4), dp(4), dp(4)) }
        val query = EditText(this).apply {
            hint = "Cari di Google atau ambil soal dari layar"; setSingleLine(true)
            setTextColor(white); setHintTextColor(0xFF9CA3B8.toInt())
        }
        googleQueryInput = query
        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        actions.addView(Button(this).apply { text = "Cari"; setOnClickListener { performGoogleSearch(query.text.toString()) } }, LinearLayout.LayoutParams(0, dp(42), 1f))
        actions.addView(Button(this).apply { text = "Crop layar"; textSize = 10f; setOnClickListener { launchScreenCapture("Google") } }, LinearLayout.LayoutParams(0, dp(42), 1f))
        box.addView(query); box.addView(actions)
        val web = WebView(this).apply {
            setBackgroundColor(Color.WHITE); settings.javaScriptEnabled = true; settings.domStorageEnabled = true
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String) { rememberHistory(url, view.title ?: url) }
            }
            loadUrl("https://www.google.com")
        }
        browserView = web
        box.addView(web, LinearLayout.LayoutParams(-1, 0, 1f))
        frame.addView(box)
    }

    private fun performGoogleSearch(query: String) {
        val q = query.trim()
        if (q.isBlank()) return
        browserView?.loadUrl("https://www.google.com/search?q=" + Uri.encode(q))
    }

    private fun browserUi(frame:FrameLayout) {
        val box=column()
        val address=EditText(this).apply { hint="Masukkan alamat atau kata kunci"; setSingleLine(true); setTextColor(white); setHintTextColor(0xFF9CA3B8.toInt()); setText("https://www.google.com") }
        browserAddressInput = address
        val controls=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL }
        val go=Button(this).apply { text="Buka"; setOnClickListener { val raw=address.text.toString().trim(); if(raw.isNotEmpty()) browserView?.loadUrl(if(raw.contains(".") && !raw.contains(" ")) if(raw.startsWith("http")) raw else "https://$raw" else "https://www.google.com/search?q="+Uri.encode(raw)) } }
        val back=Button(this).apply { text="‹"; setOnClickListener { if(browserView?.canGoBack()==true) browserView?.goBack() } }
        val forward=Button(this).apply { text="›"; setOnClickListener { if(browserView?.canGoForward()==true) browserView?.goForward() } }
        val mark=Button(this).apply { text="★"; setOnClickListener { browserView?.url?.let { saveBookmark(it,browserView?.title ?: it); Toast.makeText(this@FloatingService,"Bookmark disimpan",Toast.LENGTH_SHORT).show() } } }
        val crop=Button(this).apply { text="Crop"; textSize=10f; setOnClickListener { launchScreenCapture("Browser") } }
        listOf(go,back,forward,mark,crop).forEach { controls.addView(it,LinearLayout.LayoutParams(0,dp(42),1f)) }
        box.addView(address); box.addView(controls)
        val wv=WebView(this).apply { setBackgroundColor(Color.WHITE); settings.javaScriptEnabled=true; settings.domStorageEnabled=true; webViewClient=object:WebViewClient(){ override fun onPageFinished(view:WebView,url:String){ address.setText(url); rememberHistory(url,view.title ?: url) } }; loadUrl("https://www.google.com") }
        browserView=wv
        box.addView(wv,LinearLayout.LayoutParams(-1,0,1f))
        frame.addView(box)
    }

    private fun aiAssistantUi(frame:FrameLayout) {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(6), dp(6), dp(6), dp(6)) }
        val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        header.addView(label("LUNYX AI ASSISTANT", 14f, white, true), LinearLayout.LayoutParams(0, dp(42), 1f))
        header.addView(Button(this).apply { text = "Crop layar"; textSize = 10f; setOnClickListener { launchScreenCapture("AI") } })
        header.addView(Button(this).apply { text = "Pengaturan"; textSize = 10f; setOnClickListener { showAiSettings() } })
        root.addView(header)
        val model = prefs.getString("ai_model", "gpt-4o-mini") ?: "gpt-4o-mini"
        root.addView(label("Model: $model", 11f, 0xFFB9BED2.toInt()))
        val conversation = TextView(this).apply {
            setTextColor(white); textSize = 13f; setPadding(dp(9), dp(9), dp(9), dp(9))
            text = formatAiConversation(readAiMessages())
            setTextIsSelectable(true)
        }
        val scroll = ScrollView(this).apply { isFillViewport = true; addView(conversation) }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        val input = EditText(this).apply {
            hint = "Tulis pesan untuk Lunyx AI…"; setTextColor(white); setHintTextColor(0xFF9CA3B8.toInt())
            minLines = 2; maxLines = 4; gravity = Gravity.TOP
        }
        aiPromptInput = input
        root.addView(input)
        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val sendButton = Button(this).apply {
            text = "Kirim"; setOnClickListener {
                val prompt = input.text.toString().trim()
                if (prompt.isEmpty()) return@setOnClickListener
                val apiKey = SecureApiKeyStore.read(prefs)
                if (apiKey.isBlank()) {
                    Toast.makeText(this@FloatingService, "Atur API key terlebih dahulu", Toast.LENGTH_LONG).show()
                    showAiSettings()
                    return@setOnClickListener
                }
                input.text.clear()
                val messages = readAiMessages()
                messages.put(JSONObject().put("role", "user").put("content", prompt))
                saveAiMessages(messages)
                conversation.text = formatAiConversation(messages) + "\n\nLunyx AI: sedang berpikir…"
                scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
                setAiBusy(actions, true)
                worker.execute {
                    val answer = requestAiCompletion(messages, apiKey)
                    runOnUi {
                        val latest = readAiMessages()
                        if (answer.startsWith("[ERROR]")) {
                            conversation.text = formatAiConversation(latest) + "\n\n" + answer.removePrefix("[ERROR]")
                        } else {
                            latest.put(JSONObject().put("role", "assistant").put("content", answer))
                            while (latest.length() > 30) latest.remove(0)
                            saveAiMessages(latest)
                            conversation.text = formatAiConversation(latest)
                        }
                        setAiBusy(actions, false)
                        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
                    }
                }
            }
        }
        aiSendButton = sendButton
        actions.addView(sendButton, LinearLayout.LayoutParams(0, dp(46), 1f))
        actions.addView(Button(this).apply {
            text = "Hapus Chat"; setOnClickListener {
                prefs.edit().remove("ai_messages").apply()
                conversation.text = "Percakapan baru. Tulis pesan untuk memulai."
            }
        }, LinearLayout.LayoutParams(0, dp(46), 1f))
        root.addView(actions)
        frame.addView(root)
    }

    private fun setAiBusy(actions: LinearLayout, busy: Boolean) {
        for (i in 0 until actions.childCount) actions.getChildAt(i).isEnabled = !busy
    }

    private fun showAiSettings() {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), dp(4)) }
        val endpoint = EditText(this).apply {
            hint = "URL Chat Completions"; setTextColor(white); setHintTextColor(0xFF9CA3B8.toInt())
            setSingleLine(true); setText(prefs.getString("ai_endpoint", "https://api.openai.com/v1/chat/completions"))
        }
        val model = EditText(this).apply {
            hint = "Nama model"; setTextColor(white); setHintTextColor(0xFF9CA3B8.toInt())
            setSingleLine(true); setText(prefs.getString("ai_model", "gpt-4o-mini"))
        }
        val key = EditText(this).apply {
            hint = "API key (disimpan terenkripsi)"; setTextColor(white); setHintTextColor(0xFF9CA3B8.toInt())
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
            setSingleLine(true)
        }
        box.addView(label("Penyedia API yang kompatibel dengan format OpenAI Chat Completions.", 12f, 0xFFB9BED2.toInt()))
        box.addView(endpoint); box.addView(model); box.addView(key)
        val dialog = AlertDialog.Builder(this)
            .setTitle("Pengaturan Lunyx AI")
            .setView(box)
            .setNegativeButton("Batal", null)
            .setNeutralButton("Hapus API Key") { _, _ -> SecureApiKeyStore.save("", prefs) }
            .setPositiveButton("Simpan") { _, _ ->
                val url = endpoint.text.toString().trim()
                val modelName = model.text.toString().trim()
                if (url.startsWith("https://") && modelName.isNotBlank()) {
                    prefs.edit().putString("ai_endpoint", url).putString("ai_model", modelName).apply()
                    if (key.text.isNotBlank()) SecureApiKeyStore.save(key.text.toString().trim(), prefs)
                    Toast.makeText(this, "Pengaturan AI disimpan", Toast.LENGTH_SHORT).show()
                    panel?.let { root ->
                        val content = (root as? LinearLayout)?.getChildAt(1) as? FrameLayout
                        if (content != null) render("AI", content)
                    }
                } else Toast.makeText(this, "URL HTTPS dan nama model harus diisi", Toast.LENGTH_LONG).show()
            }.create()
        dialog.window?.setType(if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE)
        dialog.show()
    }

    private fun readAiMessages(): JSONArray = try { JSONArray(prefs.getString("ai_messages", "[]")) } catch (_: Exception) { JSONArray() }

    private fun saveAiMessages(messages: JSONArray) {
        prefs.edit().putString("ai_messages", messages.toString()).apply()
    }

    private fun formatAiConversation(messages: JSONArray): String {
        if (messages.length() == 0) return "Percakapan baru.\n\nAI memerlukan koneksi internet dan API key dari penyedia layanan."
        val out = StringBuilder()
        for (i in 0 until messages.length()) {
            val item = messages.optJSONObject(i) ?: continue
            val role = if (item.optString("role") == "assistant") "LUNYX AI" else "HE"
            out.append(role).append("\n").append(item.optString("content")).append("\n\n────────────\n\n")
        }
        return out.toString().trim()
    }

    private fun requestAiCompletion(messages: JSONArray, apiKey: String): String {
        var connection: HttpURLConnection? = null
        return try {
            val url = prefs.getString("ai_endpoint", "https://api.openai.com/v1/chat/completions")!!
            val model = prefs.getString("ai_model", "gpt-4o-mini")!!
            connection = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"; connectTimeout = 15000; readTimeout = 60000
                doOutput = true
                setRequestProperty("Authorization", "Bearer $apiKey")
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
            val body = JSONObject().put("model", model).put("messages", messages).put("temperature", 0.7)
            connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val response = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (status !in 200..299) {
                val detail = try { JSONObject(response).optJSONObject("error")?.optString("message") } catch (_: Exception) { null }
                "[ERROR]AI API ($status): ${detail ?: response.take(300)}"
            } else {
                val json = JSONObject(response)
                json.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")?.optString("content")
                    ?.takeIf { it.isNotBlank() } ?: "[ERROR]Respons AI kosong atau format respons tidak dikenali."
            }
        } catch (e: Exception) {
            "[ERROR]Tidak dapat menghubungi AI: ${e.message ?: "periksa koneksi dan pengaturan API"}"
        } finally { connection?.disconnect() }
    }

    private fun translateUi(frame:FrameLayout) {
        val box=column()
        val captureRow=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL; gravity=Gravity.CENTER_VERTICAL }
        captureRow.addView(label("AUTO TRANSLATE",14f,white,true),LinearLayout.LayoutParams(0,dp(42),1f))
        captureRow.addView(Button(this).apply { text="Crop layar"; textSize=10f; setOnClickListener { launchScreenCapture("Translate") } })
        box.addView(captureRow)
        val langs=listOf("id" to "Indonesia","en" to "English","ja" to "Japanese","ko" to "Korean","zh" to "Chinese","es" to "Spanish","fr" to "French","de" to "German")
        val src=Spinner(this); val dst=Spinner(this); val adapter=ArrayAdapter(this,android.R.layout.simple_spinner_dropdown_item,langs.map{it.second})
        src.adapter=adapter; dst.adapter=adapter; src.setSelection(0); dst.setSelection(1)
        val row=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL}; row.addView(src,LinearLayout.LayoutParams(0,dp(48),1f)); row.addView(dst,LinearLayout.LayoutParams(0,dp(48),1f)); box.addView(row)
        val input=EditText(this).apply{hint="Teks yang ingin diterjemahkan";minLines=3;gravity=Gravity.TOP;setTextColor(white);setHintTextColor(0xFF9CA3B8.toInt())}; translateInput=input; box.addView(input,LinearLayout.LayoutParams(-1,dp(110)))
        val output=TextView(this).apply{text="Hasil terjemahan";setTextColor(white);setPadding(dp(8),dp(12),dp(8),dp(12));minHeight=dp(90)}; box.addView(output)
        val translateButton = Button(this).apply{text="Terjemahkan (Internet)";setOnClickListener{
            val text=input.text.toString().trim(); if(text.isEmpty())return@setOnClickListener
            output.text="Menerjemahkan…"; val s=langs[src.selectedItemPosition].first; val t=langs[dst.selectedItemPosition].first
            worker.execute { try { val q=URLEncoder.encode(text,"UTF-8"); val conn=URL("https://api.mymemory.translated.net/get?q=$q&langpair=$s|$t").openConnection() as HttpURLConnection; conn.connectTimeout=10000;conn.readTimeout=15000; val data=org.json.JSONObject(conn.inputStream.bufferedReader().use{it.readText()}); val result=data.optJSONObject("responseData")?.optString("translatedText") ?: "Terjemahan tidak tersedia"; runOnUi{output.text=result};conn.disconnect() } catch(_:Exception){runOnUi{output.text="Tidak ada koneksi atau layanan tidak tersedia."}} }
        }}
        translateRunButton = translateButton
        box.addView(translateButton)
        frame.addView(ScrollView(this).apply{addView(box)})
    }

    private fun offlineUi(frame:FrameLayout) {
        val box=column(); box.addView(label("PENCARIAN MATERI OFFLINE",14f,white,true))
        val query=EditText(this).apply{hint="Cari materi tersimpan";setTextColor(white);setHintTextColor(0xFF9CA3B8.toInt())};box.addView(query)
        val result=TextView(this).apply{setTextColor(white);text="Materi yang disimpan di perangkat akan muncul di sini.";setPadding(0,dp(12),0,dp(12))};box.addView(result)
        box.addView(Button(this).apply{text="Cari";setOnClickListener{val q=query.text.toString().trim().lowercase();val docs=prefs.getString("library","")!!.split("\n---\n").filter{it.isNotBlank()};val hits=docs.filter{it.lowercase().contains(q)};result.text=if(q.isEmpty())"Masukkan kata kunci." else if(hits.isEmpty())"Tidak ditemukan. Tambahkan materi di bawah." else hits.joinToString("\n\n────────\n\n")}})
        val title=EditText(this).apply{hint="Judul materi";setTextColor(white);setHintTextColor(0xFF9CA3B8.toInt())};val body=EditText(this).apply{hint="Tempel / tulis materi untuk disimpan offline";minLines=4;gravity=Gravity.TOP;setTextColor(white);setHintTextColor(0xFF9CA3B8.toInt())};box.addView(title);box.addView(body)
        box.addView(Button(this).apply{text="Simpan Materi";setOnClickListener{if(title.text.isNotBlank()&&body.text.isNotBlank()){val entry=title.text.toString().trim()+"\n"+body.text.toString().trim();val old=prefs.getString("library","")?:"";prefs.edit().putString("library",if(old.isBlank())entry else "$old\n---\n$entry").apply();result.text="Materi tersimpan di perangkat.";title.text.clear();body.text.clear()}}})
        frame.addView(ScrollView(this).apply{addView(box)})
    }

    private fun toolsUi(frame:FrameLayout) {
        val box=column();box.addView(label("QUICK TOOLS",14f,white,true))
        val calc=EditText(this).apply{hint="Contoh: (25+5)*2";setTextColor(white);setHintTextColor(0xFF9CA3B8.toInt())};box.addView(calc)
        val out=TextView(this).apply{setTextColor(white);textSize=18f;setPadding(0,dp(8),0,dp(8))};box.addView(out)
        box.addView(Button(this).apply{text="Hitung";setOnClickListener{out.text=calculate(calc.text.toString())}})
        box.addView(label("CATATAN CEPAT",13f,white,true))
        val note=EditText(this).apply{hint="Catatan tersimpan lokal";minLines=4;gravity=Gravity.TOP;setTextColor(white);setHintTextColor(0xFF9CA3B8.toInt());setText(prefs.getString("note",""))};box.addView(note)
        box.addView(Button(this).apply{text="Simpan Catatan";setOnClickListener{prefs.edit().putString("note",note.text.toString()).apply();Toast.makeText(this@FloatingService,"Catatan tersimpan offline",Toast.LENGTH_SHORT).show()}})
        frame.addView(ScrollView(this).apply{addView(box)})
    }

    private fun galleryUi(frame:FrameLayout) {
        val box=column();box.addView(label("GALLERY",15f,white,true));box.addView(label("Pilih gambar dari penyimpanan perangkat.",12f,0xFFB9BED2.toInt()))
        box.addView(Button(this).apply{text="Buka Gallery / Pilih Gambar";setOnClickListener{try{startActivity(Intent(this@FloatingService,GalleryActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))}catch(_:Exception){Toast.makeText(this@FloatingService,"Gallery tidak tersedia",Toast.LENGTH_SHORT).show()}}})
        frame.addView(box)
    }

    private fun ocrUi(frame:FrameLayout) {
        val box=column()
        box.addView(label("OCR OFFLINE",15f,white,true))
        box.addView(label("Ekstrak teks dari foto atau screenshot. Model pengenalan teks disertakan di aplikasi dan dapat bekerja tanpa internet.",12f,0xFFB9BED2.toInt()))
        box.addView(Button(this).apply {
            text="Pilih gambar dan ekstrak teks"
            setOnClickListener {
                try { startActivity(Intent(this@FloatingService,OcrActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                catch (_:Exception) { Toast.makeText(this@FloatingService,"OCR tidak dapat dibuka",Toast.LENGTH_SHORT).show() }
            }
        })
        frame.addView(box)
    }

    private fun drawUi(frame:FrameLayout) {
        val box=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL}
        val tools=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL}
        val canvas=DrawCanvasView(this);drawingView=canvas
        val colors=listOf(Color.WHITE,Color.RED,Color.YELLOW,Color.CYAN,Color.GREEN,Color.MAGENTA)
        colors.forEach{c->tools.addView(Button(this).apply{text="●";setTextColor(c);setOnClickListener{canvas.setColor(c)}},LinearLayout.LayoutParams(0,dp(42),1f))}
        tools.addView(Button(this).apply{text="Undo";setOnClickListener{canvas.undo()}},LinearLayout.LayoutParams(0,dp(42),1f))
        tools.addView(Button(this).apply{text="Clear";setOnClickListener{canvas.clear()}},LinearLayout.LayoutParams(0,dp(42),1f))
        box.addView(tools);box.addView(canvas,LinearLayout.LayoutParams(-1,0,1f))
        box.addView(Button(this).apply{text="Simpan Gambar";setOnClickListener{saveDrawing(canvas)}})
        frame.addView(box)
    }

    private fun saveDrawing(view:DrawCanvasView) {
        if(view.width<=0||view.height<=0)return
        val bitmap=Bitmap.createBitmap(view.width,view.height,Bitmap.Config.ARGB_8888);view.draw(Canvas(bitmap))
        worker.execute{try{
            val name="Lunyx-Draw-${System.currentTimeMillis()}.png";val values=ContentValues().apply{put(MediaStore.Images.Media.DISPLAY_NAME,name);put(MediaStore.Images.Media.MIME_TYPE,"image/png");if(Build.VERSION.SDK_INT>=29)put(MediaStore.Images.Media.RELATIVE_PATH,Environment.DIRECTORY_PICTURES+"/Lunyx")}
            val uri=contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,values) ?: throw IllegalStateException("MediaStore insert failed")
            contentResolver.openOutputStream(uri)?.use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)} ?: throw IllegalStateException("Output stream unavailable")
            runOnUi{Toast.makeText(this,"Gambar tersimpan di Pictures/Lunyx",Toast.LENGTH_LONG).show()}
        }catch(_:Exception){runOnUi{Toast.makeText(this,"Gagal menyimpan gambar",Toast.LENGTH_SHORT).show()}}finally{bitmap.recycle()}}
    }

    private fun savedUi(frame:FrameLayout) {
        val box=column();box.addView(label("BOOKMARK",14f,white,true))
        val bookmarks=readList("bookmarks");if(bookmarks.isEmpty())box.addView(label("Belum ada bookmark.",12f,0xFFB9BED2.toInt()))
        bookmarks.forEach{raw->try{val item=JSONObject(raw);box.addView(Button(this).apply{text=item.optString("title",item.optString("url"));isAllCaps=false;setOnClickListener{render("Browser",frame);browserView?.loadUrl(item.optString("url"))}})}catch(_:Exception){}}
        box.addView(label("HISTORY",14f,white,true))
        val history=readList("history");if(history.isEmpty())box.addView(label("Belum ada riwayat.",12f,0xFFB9BED2.toInt()))
        history.asReversed().take(30).forEach{raw->try{val item=JSONObject(raw);box.addView(Button(this).apply{text=item.optString("title",item.optString("url"));isAllCaps=false;setOnClickListener{render("Browser",frame);browserView?.loadUrl(item.optString("url"))}})}catch(_:Exception){}}
        box.addView(Button(this).apply{text="Hapus Riwayat";setOnClickListener{prefs.edit().remove("history").apply();render("Saved",frame)}})
        frame.addView(ScrollView(this).apply{addView(box)})
    }

    private fun launchScreenCapture(target: String) {
        if (captureBlocked()) {
            Toast.makeText(this, "Mode privasi aktif — screen capture dinonaktifkan", Toast.LENGTH_LONG).show()
            return
        }
        closePanel()
        bubble?.visibility = View.INVISIBLE
        captureInProgress = true
        updatePrivacyIndicator()
        try {
            startActivity(Intent(this, ScreenCropActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(ScreenCropActivity.EXTRA_TARGET, target))
        } catch (e: Exception) {
            captureInProgress = false
            updatePrivacyIndicator()
            bubble?.visibility = View.VISIBLE
            Toast.makeText(this, "Screen capture tidak dapat dibuka: ${e.localizedMessage}", Toast.LENGTH_LONG).show()
        }
    }

    private fun applyScreenText(target: String, text: String) {
        when (target) {
            "Google" -> { googleQueryInput?.setText(text); performGoogleSearch(text) }
            "Browser" -> {
                browserAddressInput?.setText(text)
                browserView?.loadUrl("https://www.google.com/search?q=" + Uri.encode(text))
            }
            "AI" -> { aiPromptInput?.setText(text); aiSendButton?.performClick() }
            "Translate" -> { translateInput?.setText(text); translateRunButton?.performClick() }
        }
    }

    private fun panelDragTouch() = View.OnTouchListener { view, event ->
        val params = panelParams ?: return@OnTouchListener false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> { dragLastX = event.rawX; dragLastY = event.rawY; true }
            MotionEvent.ACTION_MOVE -> {
                params.x += (event.rawX - dragLastX).toInt(); params.y += (event.rawY - dragLastY).toInt()
                dragLastX = event.rawX; dragLastY = event.rawY
                clampPanel(params); try { panel?.let { wm.updateViewLayout(it, params) } } catch (_: Exception) { }
                true
            }
            else -> true
        }
    }

    private fun panelResizeTouch() = View.OnTouchListener { _, event ->
        val params = panelParams ?: return@OnTouchListener false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> { resizeLastX = event.rawX; resizeLastY = event.rawY; true }
            MotionEvent.ACTION_MOVE -> {
                params.width = (params.width + event.rawX - resizeLastX).toInt().coerceIn(dp(260), resources.displayMetrics.widthPixels - dp(12))
                params.height = (params.height + event.rawY - resizeLastY).toInt().coerceIn(dp(320), resources.displayMetrics.heightPixels - dp(60))
                resizeLastX = event.rawX; resizeLastY = event.rawY
                clampPanel(params); try { panel?.let { wm.updateViewLayout(it, params) } } catch (_: Exception) { }
                true
            }
            else -> true
        }
    }

    private var dragLastX = 0f
    private var dragLastY = 0f
    private var resizeLastX = 0f
    private var resizeLastY = 0f

    private fun clampPanel(params: WindowManager.LayoutParams) {
        params.x = params.x.coerceIn(0, (resources.displayMetrics.widthPixels - params.width).coerceAtLeast(0))
        params.y = params.y.coerceIn(0, (resources.displayMetrics.heightPixels - params.height).coerceAtLeast(0))
    }

    private fun bubbleUi(frame:FrameLayout) {
        val box=column();box.addView(label("PENGATURAN BUBBLE",14f,white,true))
        box.addView(label("Warna",12f,0xFFB9BED2.toInt()))
        val colors=listOf(purple to "Ungu",Color.rgb(35,160,255) to "Biru",Color.rgb(30,190,130) to "Hijau",Color.rgb(235,75,100) to "Merah",Color.BLACK to "Hitam")
        colors.forEach{(color,name)->box.addView(Button(this).apply{text=name;setOnClickListener{prefs.edit().putInt("bubble_color",color).apply();updateBubble();Toast.makeText(this@FloatingService,"Warna bubble diperbarui",Toast.LENGTH_SHORT).show()}})}
        box.addView(label("Transparansi",12f,0xFFB9BED2.toInt()))
        val alpha=SeekBar(this).apply{max=70;progress=prefs.getInt("bubble_alpha",100)-30;setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener{override fun onProgressChanged(s:SeekBar?,p:Int,u:Boolean){prefs.edit().putInt("bubble_alpha",p+30).apply();updateBubble()};override fun onStartTrackingTouch(s:SeekBar?){};override fun onStopTrackingTouch(s:SeekBar?){}})};box.addView(alpha)
        box.addView(label("Ukuran",12f,0xFFB9BED2.toInt()))
        val size=SeekBar(this).apply{max=32;progress=prefs.getInt("bubble_size",56)-44;setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener{override fun onProgressChanged(s:SeekBar?,p:Int,u:Boolean){prefs.edit().putInt("bubble_size",p+44).apply();updateBubble()};override fun onStartTrackingTouch(s:SeekBar?){};override fun onStopTrackingTouch(s:SeekBar?){}})};box.addView(size)
        frame.addView(ScrollView(this).apply{addView(box)})
    }

    private fun updateBubble(){
        val container=bubble?:return; val p=bubbleParams?:return
        val circle=container.getChildAt(0) as? TextView ?: return
        val color=prefs.getInt("bubble_color",purple); val size=prefs.getInt("bubble_size",56).coerceIn(44,76)
        circle.alpha=prefs.getInt("bubble_alpha",100).coerceIn(30,100)/100f
        circle.background=GradientDrawable().apply{shape=GradientDrawable.OVAL;setColor(color);setStroke(dp(2),white)}
        circle.layoutParams=FrameLayout.LayoutParams(dp(size),dp(size))
        p.width=dp(size);p.height=dp(size)
        try{wm.updateViewLayout(container,p)}catch(_:Exception){}
    }

    private fun privacyUi(frame: FrameLayout) {
        val box = column()
        box.addView(label("MODE PRIVASI", 14f, white, true))
        box.addView(label("Lindungi tampilan Lunyx dan kendalikan screen capture.", 12f, 0xFFB9BED2.toInt()))

        fun switchRow(title: String, key: String, onChange: (Boolean) -> Unit) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            row.addView(label(title, 13f, white), LinearLayout.LayoutParams(0, dp(42), 1f))
            row.addView(Switch(this).apply {
                isChecked = prefs.getBoolean(key, false)
                setOnCheckedChangeListener { _, checked -> prefs.edit().putBoolean(key, checked).apply(); onChange(checked) }
            })
            box.addView(row)
        }

        switchRow("Aktifkan Mode Privasi", "privacy_mode") { updatePrivacyIndicator(); refreshNotification(); scheduleAutoHide() }
        switchRow("Auto Hide saat tidak dipakai", "privacy_autohide") { if (it) scheduleAutoHide() else cancelAutoHideFade() }

        box.addView(label("Durasi Auto Hide (detik)", 12f, 0xFFB9BED2.toInt()))
        box.addView(SeekBar(this).apply {
            max = 55
            progress = (prefs.getInt("privacy_autohide_delay", 15) - 5).coerceIn(0, 55)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, u: Boolean) { prefs.edit().putInt("privacy_autohide_delay", p + 5).apply() }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        })

        switchRow("Hentikan Screen Capture", "privacy_stop_capture") { updatePrivacyIndicator() }
        switchRow("Sembunyikan Isi Notifikasi", "privacy_hide_notif") { refreshNotification() }

        box.addView(label("INDIKATOR", 13f, white, true))
        box.addView(label("Hijau = floating aktif  ·  Kuning = mode privasi aktif  ·  Merah = screen capture berjalan.", 12f, 0xFFB9BED2.toInt()))

        box.addView(Button(this).apply { text = "Quick Hide Sekarang"; setOnClickListener { quickHide() } })
        box.addView(label("Tahan bubble ±0.5 detik untuk Quick Hide, atau ketuk \"Tampilkan Lunyx\" di notifikasi untuk menampilkan kembali.", 11f, 0xFFB9BED2.toInt()))
        frame.addView(ScrollView(this).apply { addView(box) })
    }

    private fun rememberHistory(url:String,title:String){if(url.isBlank()||url=="about:blank")return;val list=readList("history").toMutableList();list.removeAll{try{JSONObject(it).optString("url")==url}catch(_:Exception){false}};list.add(JSONObject().put("url",url).put("title",title).put("time",System.currentTimeMillis()).toString());prefs.edit().putString("history",JSONArray(list.takeLast(100)).toString()).apply()}
    private fun saveBookmark(url:String,title:String){val list=readList("bookmarks").toMutableList();if(list.none{try{JSONObject(it).optString("url")==url}catch(_:Exception){false}})list.add(JSONObject().put("url",url).put("title",title).toString());prefs.edit().putString("bookmarks",JSONArray(list).toString()).apply()}
    private fun readList(key:String):List<String>{return try{val a=JSONArray(prefs.getString(key,"[]"));(0 until a.length()).map{a.getString(it)}}catch(_:Exception){emptyList()}}

    private fun calculate(s:String):String {
        return try {
            val clean=s.replace(" ", "")
            if (!clean.matches(Regex("[0-9+\\-*/().%]+"))) return "Ekspresi tidak valid"
            class Parser(val input:String) {
                var i=0
                fun expr():Double { var x=term(); while(i<input.length&&(input[i]=='+'||input[i]=='-')) { val op=input[i++]; val y=term(); x=if(op=='+') x+y else x-y }; return x }
                fun term():Double { var x=factor(); while(i<input.length&&(input[i]=='*'||input[i]=='/'||input[i]=='%')) { val op=input[i++]; val y=factor(); x=when(op) {'*'->x*y; '/'->x/y; else->x%y} }; return x }
                fun factor():Double {
                    if(i<input.length&&(input[i]=='+'||input[i]=='-')) { val neg=input[i++]=='-'; val v=factor(); return if(neg) -v else v }
                    if(i<input.length&&input[i]=='(') { i++; val v=expr(); require(i<input.length&&input[i++]==')'); return v }
                    val begin=i; while(i<input.length&&(input[i].isDigit()||input[i]=='.')) i++; require(i>begin); return input.substring(begin,i).toDouble()
                }
            }
            val parser=Parser(clean); val value=parser.expr(); require(parser.i==clean.length)
            if(value.isFinite()) value.toString() else "Hasil tidak valid"
        } catch(_:Exception) { "Periksa format perhitungan" }
    }

    private fun column()=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(dp(6),dp(6),dp(6),dp(6))}
    private fun label(t:String,size:Float,color:Int,bold:Boolean=false)=TextView(this).apply{text=t;textSize=size;setTextColor(color);if(bold)typeface=Typeface.DEFAULT_BOLD;setPadding(0,dp(6),0,dp(6))}
    private fun rounded(color:Int,radius:Int)=GradientDrawable().apply{setColor(color);cornerRadius=radius.toFloat();setStroke(dp(1),0xFF343B59.toInt())}
    private fun dp(v:Int)=(v*resources.displayMetrics.density).toInt()
    private fun runOnUi(action:()->Unit){android.os.Handler(mainLooper).post(action)}
    private fun closePanel(){
        browserView?.stopLoading(); browserView?.destroy(); browserView=null; drawingView=null
        googleQueryInput=null; browserAddressInput=null; aiPromptInput=null; aiSendButton=null; translateInput=null; translateRunButton=null
        panel?.let{try{wm.removeView(it)}catch(_:Exception){}}; panel=null; panelParams=null
        scheduleAutoHide()
    }
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int)=START_STICKY
    override fun onDestroy(){
        try { unregisterReceiver(screenResultReceiver) } catch (_: Exception) { }
        idleHandler.removeCallbacksAndMessages(null)
        closePanel(); bubble?.let{try{wm.removeView(it)}catch(_:Exception){}}; bubble=null; worker.shutdownNow(); super.onDestroy()
    }
    override fun onBind(intent:Intent?):IBinder?=null
}
