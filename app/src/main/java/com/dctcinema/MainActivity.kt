package com.dctcinema

import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.LayoutInflater
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import android.widget.TextView
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen

class MainActivity : Activity() {
    private lateinit var webView: WebView
    private lateinit var splashOverlay: View
    private var fileCallback: ValueCallback<Array<Uri>>? = null
    private val fileRequest = 1001
    private val siteUrl = "https://passshare7-art.github.io/Cinema/"
    private val mainHandler = Handler(Looper.getMainLooper())
    private val splashStartedAt = SystemClock.elapsedRealtime()
    @Volatile private var firstPageFinished = false
    private var splashTimedOut = false
    private var revealStarted = false
    private val minimumSplashMs = 2300L
    private val maximumSplashWaitMs = 4000L

    override fun onCreate(savedInstanceState: Bundle?) {
        // Android 12+ system splash; the compat library also supplies the launch theme
        // behavior on older Android versions.
        val splashScreen = installSplashScreen()
        splashScreen.setKeepOnScreenCondition {
            !firstPageFinished && !splashTimedOut &&
                SystemClock.elapsedRealtime() - splashStartedAt < maximumSplashWaitMs
        }

        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(11, 11, 20)
        window.navigationBarColor = Color.rgb(11, 11, 20)
        window.decorView.systemUiVisibility = 0

        val root = LayoutInflater.from(this).inflate(R.layout.activity_main, null, false) as android.widget.FrameLayout
        webView = WebView(this).apply {
            setBackgroundColor(Color.rgb(11, 11, 20))
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        root.addView(webView, 0, android.widget.FrameLayout.LayoutParams(
            android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
            android.widget.FrameLayout.LayoutParams.MATCH_PARENT
        ))
        splashOverlay = root.findViewById(R.id.splashOverlay)
        setContentView(root)

        configureWebView()
        if (savedInstanceState == null) {
            webView.loadUrl(siteUrl)
        } else {
            val restored = webView.restoreState(savedInstanceState)
            if (restored == null) webView.loadUrl(siteUrl)
        }

        // Hard stop for slow/offline connections. The native overlay still completes
        // its short animation, then reveals the dark WebView instead of hanging forever.
        mainHandler.postDelayed({
            splashTimedOut = true
            scheduleSplashReveal()
        }, maximumSplashWaitMs)

        // Also wait for the minimum branded animation if the page loads very quickly.
        mainHandler.postDelayed({ scheduleSplashReveal() }, minimumSplashMs)
        playSplashEntrance()
    }

    private fun configureWebView() {
        webView.settings.javaScriptEnabled = true
        webView.settings.domStorageEnabled = true
        webView.settings.databaseEnabled = true
        webView.settings.allowFileAccess = true
        webView.settings.allowContentAccess = true
        webView.settings.javaScriptCanOpenWindowsAutomatically = true
        webView.settings.setSupportMultipleWindows(false)

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val uri = request.url
                return if (uri.host == "passshare7-art.github.io") false else {
                    try { startActivity(Intent(Intent.ACTION_VIEW, uri)) } catch (_: Exception) {}
                    true
                }
            }

            override fun onPageFinished(view: WebView, url: String) {
                super.onPageFinished(view, url)
                firstPageFinished = true
                scheduleSplashReveal()
            }

            override fun onReceivedError(
                view: WebView,
                request: WebResourceRequest,
                error: android.webkit.WebResourceError
            ) {
                super.onReceivedError(view, request, error)
                if (request.isForMainFrame) {
                    firstPageFinished = true
                    scheduleSplashReveal()
                }
            }

            override fun onReceivedHttpError(
                view: WebView,
                request: WebResourceRequest,
                errorResponse: android.webkit.WebResourceResponse
            ) {
                super.onReceivedHttpError(view, request, errorResponse)
                if (request.isForMainFrame) {
                    firstPageFinished = true
                    scheduleSplashReveal()
                }
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onShowFileChooser(
                view: WebView,
                callback: ValueCallback<Array<Uri>>,
                params: FileChooserParams
            ): Boolean {
                fileCallback?.onReceiveValue(null)
                fileCallback = callback
                return try {
                    startActivityForResult(params.createIntent(), fileRequest)
                    true
                } catch (_: ActivityNotFoundException) {
                    fileCallback = null
                    Toast.makeText(this@MainActivity, "No file picker available", Toast.LENGTH_SHORT).show()
                    false
                }
            }
        }
    }

    private fun playSplashEntrance() {
        val glow = splashOverlay.findViewById<View>(R.id.splashGlow)
        val logo = splashOverlay.findViewById<View>(R.id.splashLogo)
        val sheen = splashOverlay.findViewById<View>(R.id.logoSheen)
        val title = splashOverlay.findViewById<TextView>(R.id.splashTitle)
        val tagline = splashOverlay.findViewById<TextView>(R.id.splashTagline)

        glow.alpha = 0f
        logo.alpha = 0f
        logo.scaleX = 0.8f
        logo.scaleY = 0.8f
        title.alpha = 0f
        title.translationY = 18f
        tagline.alpha = 0f
        tagline.translationY = 12f

        ObjectAnimator.ofFloat(glow, View.ALPHA, 0f, 1f).setDuration(950).start()

        AnimatorSet().apply {
            playTogether(
                ObjectAnimator.ofFloat(logo, View.ALPHA, 0f, 1f),
                ObjectAnimator.ofFloat(logo, View.SCALE_X, 0.8f, 1f),
                ObjectAnimator.ofFloat(logo, View.SCALE_Y, 0.8f, 1f)
            )
            duration = 850
            interpolator = OvershootInterpolator(1.15f)
            startDelay = 120
            start()
        }

        ObjectAnimator.ofFloat(sheen, View.TRANSLATION_X, -190f, 190f).apply {
            duration = 1050
            startDelay = 650
            interpolator = DecelerateInterpolator()
            start()
        }

        AnimatorSet().apply {
            playTogether(
                ObjectAnimator.ofFloat(title, View.ALPHA, 0f, 1f),
                ObjectAnimator.ofFloat(title, View.TRANSLATION_Y, 18f, 0f)
            )
            duration = 650
            startDelay = 520
            interpolator = DecelerateInterpolator()
            start()
        }

        AnimatorSet().apply {
            playTogether(
                ObjectAnimator.ofFloat(tagline, View.ALPHA, 0f, 1f),
                ObjectAnimator.ofFloat(tagline, View.TRANSLATION_Y, 12f, 0f)
            )
            duration = 650
            startDelay = 820
            interpolator = DecelerateInterpolator()
            start()
        }
    }

    private fun scheduleSplashReveal() {
        if (revealStarted) return
        val elapsed = SystemClock.elapsedRealtime() - splashStartedAt
        if (!firstPageFinished && !splashTimedOut && elapsed < maximumSplashWaitMs) return
        if (elapsed < minimumSplashMs) {
            mainHandler.postDelayed({ scheduleSplashReveal() }, minimumSplashMs - elapsed)
            return
        }
        revealStarted = true
        splashOverlay.animate()
            .alpha(0f)
            .setDuration(420L)
            .withEndAction {
                (splashOverlay.parent as? android.view.ViewGroup)?.removeView(splashOverlay)
            }
            .start()
    }

    @Deprecated("Deprecated in Android API")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == fileRequest) {
            val result = if (resultCode == RESULT_OK) WebChromeClient.FileChooserParams.parseResult(resultCode, data) else null
            fileCallback?.onReceiveValue(result)
            fileCallback = null
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        webView.saveState(outState)
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        if (::webView.isInitialized) webView.destroy()
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (::webView.isInitialized && webView.canGoBack()) webView.goBack() else super.onBackPressed()
    }
}
