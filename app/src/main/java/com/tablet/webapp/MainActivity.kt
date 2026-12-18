package com.tablet.webapp

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private lateinit var errorOverlay: FrameLayout
    private lateinit var retryButton: Button
    private lateinit var errorTitleText: TextView
    private lateinit var errorSubText: TextView

    private var defaultUserAgent: String = ""
    private var lastAttemptedUrl: String = ""
    private var hasMainFrameError: Boolean = false
    private var isSettingsDialogShowing: Boolean = false

    // 隐藏手势状态机：先右上 5 次 -> 4 秒内右下 5 次
    private enum class GestureStage { IDLE, TOP_RIGHT, WAIT_BOTTOM_RIGHT }
    private var gestureStage = GestureStage.IDLE
    private var gestureTapCount = 0
    private var lastGestureTapTime = 0L

    // 后台每 5 秒自动重试
    private val retryHandler = Handler(Looper.getMainLooper())
    private val retryRunnable = Runnable {
        if (!isSettingsDialogShowing && errorOverlay.visibility == View.VISIBLE) {
            val retryUrl = lastAttemptedUrl.ifBlank {
                getPrefs().getString(KEY_URL, "") ?: ""
            }
            if (retryUrl.isNotBlank()) {
                hasMainFrameError = false
                webView.loadUrl(retryUrl)
            }
        }
    }

    companion object {
        private const val PREFS_NAME = "tablet_webapp_prefs"
        private const val KEY_URL = "target_url"
        private const val KEY_DESKTOP_UA = "use_desktop_ua"
        private const val KEY_ALLOW_ZOOM = "allow_zoom"
        private const val KEY_ORIENTATION = "screen_orientation"

        private const val ORIENTATION_LANDSCAPE = 0
        private const val ORIENTATION_PORTRAIT = 1
        private const val ORIENTATION_AUTO = 2

        private const val TAP_INTERVAL_MS = 1500L
        private const val CORNER_SWITCH_TIMEOUT_MS = 4000L
        private const val AUTO_RETRY_DELAY_MS = 5000L
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // 读取并应用保存的屏幕方向
        applyOrientation()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }

        setContentView(R.layout.activity_main)
        hideSystemUI()

        webView = findViewById(R.id.webView)
        errorOverlay = findViewById(R.id.errorOverlay)
        retryButton = findViewById(R.id.retryButton)
        errorTitleText = findViewById(R.id.errorTitleText)
        errorSubText = findViewById(R.id.errorSubText)

        defaultUserAgent = webView.settings.userAgentString

        // 左上角手动刷新重连按钮
        retryButton.setOnClickListener {
            val retryUrl = lastAttemptedUrl.ifBlank {
                getPrefs().getString(KEY_URL, "") ?: ""
            }
            if (retryUrl.isNotBlank()) {
                cancelAutoRetry()
                errorTitleText.text = "正在重新连接…"
                errorSubText.text = "请稍候，若连接失败将继续自动重试"
                hasMainFrameError = false
                webView.stopLoading()
                webView.loadUrl(retryUrl)
            } else {
                showSettingsDialog(isFirstLaunch = true)
            }
        }

        setupWebView()
        setupBackPress()

        val savedUrl = getPrefs().getString(KEY_URL, "") ?: ""
        if (savedUrl.isBlank()) {
            showSettingsDialog(isFirstLaunch = true)
        } else {
            loadTargetUrl(savedUrl)
        }
    }

    private fun applyOrientation() {
        requestedOrientation = when (getPrefs().getInt(KEY_ORIENTATION, ORIENTATION_LANDSCAPE)) {
            ORIENTATION_PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            ORIENTATION_AUTO -> ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
            else -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
    }

    private fun loadTargetUrl(url: String) {
        cancelAutoRetry()
        lastAttemptedUrl = url
        hasMainFrameError = false
        webView.loadUrl(url)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWebView() {
        val settings = webView.settings
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.databaseEnabled = true
        settings.useWideViewPort = true
        settings.loadWithOverviewMode = true
        settings.mediaPlaybackRequiresUserGesture = false
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW

        applyDynamicSettings()

        val cookieManager = CookieManager.getInstance()
        cookieManager.setAcceptCookie(true)
        cookieManager.setAcceptThirdPartyCookies(webView, true)

        webView.webChromeClient = WebChromeClient()

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                val url = request?.url?.toString() ?: return false
                if (url.startsWith("http://") || url.startsWith("https://")) {
                    if (request.isForMainFrame) {
                        lastAttemptedUrl = url
                    }
                    return false
                }
                return true
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                super.onPageStarted(view, url, favicon)
                if (url != null && (url.startsWith("http://") || url.startsWith("https://"))) {
                    lastAttemptedUrl = url
                    hasMainFrameError = false
                }
            }

            // 断网、超时、域名解析失败、拒绝连接等网络错误
            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?
            ) {
                super.onReceivedError(view, request, error)
                if (request?.isForMainFrame == true) {
                    hasMainFrameError = true
                    showErrorOverlay()
                }
            }

            // 服务器返回 404 / 500 / 502 / 503 等 HTTP 状态错误
            override fun onReceivedHttpError(
                view: WebView?,
                request: WebResourceRequest?,
                errorResponse: WebResourceResponse?
            ) {
                super.onReceivedHttpError(view, request, errorResponse)
                val statusCode = errorResponse?.statusCode ?: 0
                if (request?.isForMainFrame == true && statusCode >= 400) {
                    hasMainFrameError = true
                    showErrorOverlay()
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                if (hasMainFrameError) {
                    scheduleAutoRetry()
                } else if (url != null && (url.startsWith("http://") || url.startsWith("https://"))) {
                    hideErrorOverlay()
                }
            }
        }
    }

    private fun showErrorOverlay() {
        webView.visibility = View.INVISIBLE
        errorTitleText.text = "网络连接异常或服务暂不可用"
        errorSubText.text = "请检查平板网络设置，系统正在自动重试连接…"
        errorOverlay.visibility = View.VISIBLE
        scheduleAutoRetry()
    }

    private fun hideErrorOverlay() {
        cancelAutoRetry()
        errorOverlay.visibility = View.GONE
        webView.visibility = View.VISIBLE
    }

    private fun scheduleAutoRetry() {
        retryHandler.removeCallbacks(retryRunnable)
        if (!isSettingsDialogShowing && errorOverlay.visibility == View.VISIBLE) {
            retryHandler.postDelayed(retryRunnable, AUTO_RETRY_DELAY_MS)
        }
    }

    private fun cancelAutoRetry() {
        retryHandler.removeCallbacks(retryRunnable)
    }

    private fun applyDynamicSettings() {
        val prefs = getPrefs()
        val useDesktopUa = prefs.getBoolean(KEY_DESKTOP_UA, false)
        val allowZoom = prefs.getBoolean(KEY_ALLOW_ZOOM, false)

        val settings = webView.settings
        settings.userAgentString = if (useDesktopUa) {
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
        } else {
            defaultUserAgent
        }
        settings.setSupportZoom(allowZoom)
        settings.builtInZoomControls = allowZoom
        settings.displayZoomControls = false
    }

    private fun setupBackPress() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (errorOverlay.visibility != View.VISIBLE && webView.canGoBack()) {
                    webView.goBack()
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })
    }

    // 双角隐藏手势：先右上角连点 5 次 -> 4 秒内右下角连点 5 次
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (!isSettingsDialogShowing && ev.action == MotionEvent.ACTION_DOWN && ev.pointerCount == 1) {
            handleHiddenGestureTap(ev)
        }
        return super.dispatchTouchEvent(ev)
    }

    private fun handleHiddenGestureTap(ev: MotionEvent) {
        val now = SystemClock.elapsedRealtime()
        val inTopRight = isInTopRightCorner(ev)
        val inBottomRight = isInBottomRightCorner(ev)

        when (gestureStage) {
            GestureStage.IDLE -> {
                if (inTopRight) {
                    gestureStage = GestureStage.TOP_RIGHT
                    gestureTapCount = 1
                    lastGestureTapTime = now
                }
            }

            GestureStage.TOP_RIGHT -> {
                if (inTopRight) {
                    if (now - lastGestureTapTime <= TAP_INTERVAL_MS) {
                        gestureTapCount++
                        lastGestureTapTime = now
                        if (gestureTapCount >= 5) {
                            gestureStage = GestureStage.WAIT_BOTTOM_RIGHT
                            gestureTapCount = 0
                            lastGestureTapTime = now
                        }
                    } else {
                        gestureTapCount = 1
                        lastGestureTapTime = now
                    }
                } else {
                    resetGesture()
                }
            }

            GestureStage.WAIT_BOTTOM_RIGHT -> {
                if (inBottomRight) {
                    val allowedInterval =
                        if (gestureTapCount == 0) CORNER_SWITCH_TIMEOUT_MS else TAP_INTERVAL_MS
                    if (now - lastGestureTapTime <= allowedInterval) {
                        gestureTapCount++
                        lastGestureTapTime = now
                        if (gestureTapCount >= 5) {
                            resetGesture()
                            showSettingsDialog(isFirstLaunch = false)
                        }
                    } else {
                        resetGesture()
                    }
                } else if (gestureTapCount == 0 && inTopRight && now - lastGestureTapTime <= TAP_INTERVAL_MS) {
                    lastGestureTapTime = now
                } else {
                    resetGesture()
                    if (inTopRight) {
                        gestureStage = GestureStage.TOP_RIGHT
                        gestureTapCount = 1
                        lastGestureTapTime = now
                    }
                }
            }
        }
    }

    private fun resetGesture() {
        gestureStage = GestureStage.IDLE
        gestureTapCount = 0
        lastGestureTapTime = 0L
    }

    private fun isInTopRightCorner(ev: MotionEvent): Boolean {
        val cornerSizePx = 110f * resources.displayMetrics.density
        val width = window.decorView.width.toFloat()
        return width > 0f && ev.x >= (width - cornerSizePx) && ev.y <= cornerSizePx
    }

    private fun isInBottomRightCorner(ev: MotionEvent): Boolean {
        val cornerSizePx = 110f * resources.displayMetrics.density
        val width = window.decorView.width.toFloat()
        val height = window.decorView.height.toFloat()
        return width > 0f && height > 0f &&
            ev.x >= (width - cornerSizePx) && ev.y >= (height - cornerSizePx)
    }

    private fun showSettingsDialog(isFirstLaunch: Boolean) {
        if (isSettingsDialogShowing) return
        isSettingsDialogShowing = true
        cancelAutoRetry()

        val prefs = getPrefs()
        val currentUrl = prefs.getString(KEY_URL, "") ?: ""
        val currentDesktopUa = prefs.getBoolean(KEY_DESKTOP_UA, false)
        val currentAllowZoom = prefs.getBoolean(KEY_ALLOW_ZOOM, false)
        val currentOrientation = prefs.getInt(KEY_ORIENTATION, ORIENTATION_LANDSCAPE)

        val density = resources.displayMetrics.density
        val pad = (20 * density).toInt()

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, pad / 2)
        }

        val hintText = TextView(this).apply {
            text = "呼出方式：先连续点击【右上角】5 次，再于 4 秒内连续点击【右下角】5 次。"
            textSize = 13f
            setPadding(0, 0, 0, (12 * density).toInt())
        }

        val urlInput = EditText(this).apply {
            hint = "请输入网址，例如 http://192.168.1.100:8080"
            setText(currentUrl)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            maxLines = 3
        }

        val orientationLabel = TextView(this).apply {
            text = "屏幕方向锁定："
            textSize = 14f
            setPadding(0, (12 * density).toInt(), 0, (4 * density).toInt())
        }

        val rbLandscape = RadioButton(this).apply {
            id = View.generateViewId()
            text = "横向锁定（支持正反横屏）"
        }
        val rbPortrait = RadioButton(this).apply {
            id = View.generateViewId()
            text = "竖向锁定（支持正反竖屏）"
        }
        val rbAuto = RadioButton(this).apply {
            id = View.generateViewId()
            text = "跟随平板自动旋转"
        }

        val orientationGroup = RadioGroup(this).apply {
            addView(rbLandscape)
            addView(rbPortrait)
            addView(rbAuto)
            when (currentOrientation) {
                ORIENTATION_PORTRAIT -> check(rbPortrait.id)
                ORIENTATION_AUTO -> check(rbAuto.id)
                else -> check(rbLandscape.id)
            }
        }

        val desktopUaCheck = CheckBox(this).apply {
            text = "强制电脑版视图 (PC User-Agent)"
            isChecked = currentDesktopUa
            setPadding(0, (8 * density).toInt(), 0, 0)
        }

        val zoomCheck = CheckBox(this).apply {
            text = "允许双指缩放网页"
            isChecked = currentAllowZoom
        }

        container.addView(hintText)
        container.addView(urlInput)
        container.addView(orientationLabel)
        container.addView(orientationGroup)
        container.addView(desktopUaCheck)
        container.addView(zoomCheck)

        val scrollView = ScrollView(this).apply {
            addView(container)
        }

        val dialog = AlertDialog.Builder(this)
            .setTitle(if (isFirstLaunch) "首次使用 - 请设置目标网址" else "应用设置（隐藏入口）")
            .setView(scrollView)
            .setCancelable(!isFirstLaunch)
            .setPositiveButton("保存并打开", null)
            .apply {
                if (!isFirstLaunch) {
                    setNeutralButton("刷新网页") { _, _ ->
                        val reloadUrl = lastAttemptedUrl.ifBlank { currentUrl }
                        if (reloadUrl.isNotBlank()) {
                            if (errorOverlay.visibility == View.VISIBLE) {
                                errorSubText.text = "正在重新连接…"
                            }
                            loadTargetUrl(reloadUrl)
                        }
                    }
                    setNegativeButton("取消", null)
                }
            }
            .create()

        dialog.setOnDismissListener {
            isSettingsDialogShowing = false
            hideSystemUI()
            if (errorOverlay.visibility == View.VISIBLE) {
                scheduleAutoRetry()
            }
        }
        dialog.show()

        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            var inputUrl = urlInput.text.toString().trim()
            if (inputUrl.isEmpty()) {
                Toast.makeText(this, "请先输入目标网址", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            if (!inputUrl.startsWith("http://") && !inputUrl.startsWith("https://")) {
                inputUrl = "http://$inputUrl"
            }

            val selectedOrientation = when (orientationGroup.checkedRadioButtonId) {
                rbPortrait.id -> ORIENTATION_PORTRAIT
                rbAuto.id -> ORIENTATION_AUTO
                else -> ORIENTATION_LANDSCAPE
            }

            prefs.edit()
                .putString(KEY_URL, inputUrl)
                .putInt(KEY_ORIENTATION, selectedOrientation)
                .putBoolean(KEY_DESKTOP_UA, desktopUaCheck.isChecked)
                .putBoolean(KEY_ALLOW_ZOOM, zoomCheck.isChecked)
                .apply()

            applyOrientation()
            applyDynamicSettings()

            if (errorOverlay.visibility == View.VISIBLE) {
                errorTitleText.text = "正在连接目标服务"
                errorSubText.text = "请稍候…"
            }

            dialog.dismiss()
            loadTargetUrl(inputUrl)
        }
    }

    private fun getPrefs() = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun hideSystemUI() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            hideSystemUI()
        }
    }

    override fun onResume() {
        super.onResume()
        webView.onResume()
        hideSystemUI()
        if (errorOverlay.visibility == View.VISIBLE && !isSettingsDialogShowing) {
            scheduleAutoRetry()
        }
    }

    override fun onPause() {
        cancelAutoRetry()
        webView.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        cancelAutoRetry()
        webView.destroy()
        super.onDestroy()
    }
}
