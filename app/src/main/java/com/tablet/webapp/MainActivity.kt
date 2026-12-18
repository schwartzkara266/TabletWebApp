package com.tablet.webapp

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.text.InputType
import android.view.MotionEvent
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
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
    private var defaultUserAgent: String = ""

    // 隐藏入口点击计数：连续快速点击屏幕右上角 5 次
    private var cornerTapCount = 0
    private var lastTapTime = 0L

    companion object {
        private const val PREFS_NAME = "tablet_webapp_prefs"
        private const val KEY_URL = "target_url"
        private const val KEY_DESKTOP_UA = "use_desktop_ua"
        private const val KEY_ALLOW_ZOOM = "allow_zoom"
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // 适配刘海屏/挖孔屏完全铺满
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }

        setContentView(R.layout.activity_main)
        hideSystemUI()

        webView = findViewById(R.id.webView)
        defaultUserAgent = webView.settings.userAgentString

        setupWebView()
        setupBackPress()

        // 读取已保存的网址，如果从未设置过，则自动弹出设置窗口
        val savedUrl = getPrefs().getString(KEY_URL, "") ?: ""
        if (savedUrl.isBlank()) {
            showSettingsDialog(isFirstLaunch = true)
        } else {
            webView.loadUrl(savedUrl)
        }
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

        // 开启 Cookie（含跨域/内嵌页面登录维持）
        val cookieManager = CookieManager.getInstance()
        cookieManager.setAcceptCookie(true)
        cookieManager.setAcceptThirdPartyCookies(webView, true)

        // 支持网页 alert 弹窗等常规交互
        webView.webChromeClient = WebChromeClient()

        // 拦截外部跳转，所有 http/https 均在 App 内部打开
        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                val url = request?.url?.toString() ?: return false
                return !(url.startsWith("http://") || url.startsWith("https://"))
            }
        }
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
                if (webView.canGoBack()) {
                    webView.goBack()
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })
    }

    // 监听全局触摸事件，实现不遮挡网页正常点击的隐藏入口（屏幕右上角连点 5 次）
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.action == MotionEvent.ACTION_DOWN && ev.pointerCount == 1) {
            if (isInTopRightCorner(ev)) {
                val now = SystemClock.elapsedRealtime()
                if (now - lastTapTime <= 1000L) {
                    cornerTapCount++
                } else {
                    cornerTapCount = 1
                }
                lastTapTime = now
                if (cornerTapCount >= 5) {
                    cornerTapCount = 0
                    showSettingsDialog(isFirstLaunch = false)
                }
            } else {
                cornerTapCount = 0
            }
        }
        return super.dispatchTouchEvent(ev)
    }

    private fun isInTopRightCorner(ev: MotionEvent): Boolean {
        val cornerSizePx = 100f * resources.displayMetrics.density
        val screenWidth = resources.displayMetrics.widthPixels
        return ev.x >= (screenWidth - cornerSizePx) && ev.y <= cornerSizePx
    }

    private fun showSettingsDialog(isFirstLaunch: Boolean) {
        val prefs = getPrefs()
        val currentUrl = prefs.getString(KEY_URL, "") ?: ""
        val currentDesktopUa = prefs.getBoolean(KEY_DESKTOP_UA, false)
        val currentAllowZoom = prefs.getBoolean(KEY_ALLOW_ZOOM, false)

        val density = resources.displayMetrics.density
        val pad = (20 * density).toInt()

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, 0)
        }

        val hintText = TextView(this).apply {
            text = "提示：日常使用时，快速连点屏幕【右上角】5 次可随时呼出此设置。"
            textSize = 13f
            setPadding(0, 0, 0, (12 * density).toInt())
        }

        val urlInput = EditText(this).apply {
            hint = "请输入网址，例如 http://192.168.1.100:8080"
            setText(currentUrl)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            maxLines = 3
        }

        val desktopUaCheck = CheckBox(this).apply {
            text = "强制电脑版视图 (PC User-Agent)"
            isChecked = currentDesktopUa
        }

        val zoomCheck = CheckBox(this).apply {
            text = "允许双指缩放网页"
            isChecked = currentAllowZoom
        }

        container.addView(hintText)
        container.addView(urlInput)
        container.addView(desktopUaCheck)
        container.addView(zoomCheck)

        val dialog = AlertDialog.Builder(this)
            .setTitle(if (isFirstLaunch) "首次使用 - 请设置目标网址" else "应用设置（隐藏入口）")
            .setView(container)
            .setCancelable(!isFirstLaunch)
            .setPositiveButton("保存并打开", null)
            .apply {
                if (!isFirstLaunch) {
                    setNeutralButton("刷新网页") { _, _ ->
                        webView.reload()
                        hideSystemUI()
                    }
                    setNegativeButton("取消") { _, _ ->
                        hideSystemUI()
                    }
                }
            }
            .create()

        dialog.setOnDismissListener { hideSystemUI() }
        dialog.show()

        // 防止空网址时误关闭弹窗
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            var inputUrl = urlInput.text.toString().trim()
            if (inputUrl.isEmpty()) {
                Toast.makeText(this, "请先输入目标网址", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            if (!inputUrl.startsWith("http://") && !inputUrl.startsWith("https://")) {
                inputUrl = "http://$inputUrl"
            }

            prefs.edit()
                .putString(KEY_URL, inputUrl)
                .putBoolean(KEY_DESKTOP_UA, desktopUaCheck.isChecked)
                .putBoolean(KEY_ALLOW_ZOOM, zoomCheck.isChecked)
                .apply()

            applyDynamicSettings()
            webView.loadUrl(inputUrl)
            dialog.dismiss()
            hideSystemUI()
        }
    }

    private fun getPrefs() = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    // 沉浸式全屏：隐藏状态栏与底部导航栏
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
    }

    override fun onPause() {
        webView.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        webView.destroy()
        super.onDestroy()
    }
}
