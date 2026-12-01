package com.dctcinema

import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.app.Activity
import android.app.AlertDialog
import android.app.DownloadManager
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.TextView
import android.widget.Toast
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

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
    private val updatePrefs by lazy { getSharedPreferences("dct_updates", MODE_PRIVATE) }
    private var updateReceiverRegistered = false

    private val downloadReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val completedId = intent?.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L) ?: -1L
            val expectedId = updatePrefs.getLong("download_id", -1L)
            if (completedId == expectedId) {
                val manager = getSystemService(DOWNLOAD_SERVICE) as DownloadManager
                val query = DownloadManager.Query().setFilterById(completedId)
                manager.query(query).use { cursor ->
                    if (cursor.moveToFirst()) {
                        val status = cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                        if (status == DownloadManager.STATUS_SUCCESSFUL) {
                            updatePrefs.edit().putBoolean("download_ready", true).apply()
                            installDownloadedUpdate()
                        } else {
                            Toast.makeText(this@MainActivity, "DCT Cinema update download failed.", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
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

        registerUpdateReceiver()
        configureWebView()
        if (savedInstanceState == null) {
            webView.loadUrl(siteUrl)
        } else {
            val restored = webView.restoreState(savedInstanceState)
            if (restored == null) webView.loadUrl(siteUrl)
        }

        mainHandler.postDelayed({
            splashTimedOut = true
            scheduleSplashReveal()
        }, maximumSplashWaitMs)
        mainHandler.postDelayed({ scheduleSplashReveal() }, minimumSplashMs)
        playSplashEntrance()

        // Check quietly in the background; only show a dialog when a newer release exists.
        checkForAppUpdate()
    }

    private fun registerUpdateReceiver() {
        val filter = IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE)
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(downloadReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(downloadReceiver, filter)
        }
        updateReceiverRegistered = true
    }

    private fun checkForAppUpdate() {
        Thread {
            var connection: HttpURLConnection? = null
            try {
                connection = (URL("https://api.github.com/repos/passshare7-art/Cinema/releases/latest").openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 7000
                    readTimeout = 7000
                    setRequestProperty("Accept", "application/vnd.github+json")
                    setRequestProperty("User-Agent", "DCT-Cinema-Android")
                }
                if (connection.responseCode !in 200..299) return@Thread
                val release = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
                val tag = release.optString("tag_name")
                val latestCode = tag.removePrefix("v").substringBefore("-").toLongOrNull() ?: return@Thread
                val installedCode = if (Build.VERSION.SDK_INT >= 28) {
                    packageManager.getPackageInfo(packageName, 0).longVersionCode
                } else {
                    @Suppress("DEPRECATION")
                    packageManager.getPackageInfo(packageName, 0).versionCode.toLong()
                }
                if (latestCode <= installedCode) return@Thread

                val assets = release.optJSONArray("assets") ?: return@Thread
                var apkUrl: String? = null
                for (i in 0 until assets.length()) {
                    val asset = assets.optJSONObject(i) ?: continue
                    if (asset.optString("name") == "app-release.apk") {
                        apkUrl = asset.optString("browser_download_url")
                        break
                    }
                }
                val downloadUrl = apkUrl ?: return@Thread
                val latestName = release.optString("name", tag)
                mainHandler.post {
                    if (!isFinishing && !isDestroyed) showUpdateDialog(latestName, downloadUrl, latestCode)
                }
            } catch (_: Exception) {
                // Update checks are optional; the app continues working offline.
            } finally {
                connection?.disconnect()
            }
        }.start()
    }

    private fun showUpdateDialog(versionName: String, downloadUrl: String, versionCode: Long) {
        if (isFinishing || isDestroyed) return
        AlertDialog.Builder(this)
            .setTitle("DCT Cinema update available")
            .setMessage("$versionName is ready. Update now to get the latest improvements.")
            .setPositiveButton("Download & Install") { _, _ -> downloadUpdate(downloadUrl, versionCode) }
            .setNegativeButton("Later", null)
            .setCancelable(true)
            .show()
    }

    private fun downloadUpdate(downloadUrl: String, versionCode: Long) {
        try {
            val manager = getSystemService(DOWNLOAD_SERVICE) as DownloadManager
            val request = DownloadManager.Request(Uri.parse(downloadUrl))
                .setTitle("DCT Cinema update")
                .setDescription("Downloading version $versionCode")
                .setMimeType("application/vnd.android.package-archive")
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, "DCT-Cinema-update.apk")
            val id = manager.enqueue(request)
            updatePrefs.edit()
                .putLong("download_id", id)
                .putBoolean("download_ready", false)
                .apply()
            Toast.makeText(this, "Downloading DCT Cinema update…", Toast.LENGTH_LONG).show()
        } catch (_: Exception) {
            Toast.makeText(this, "Could not start the update download.", Toast.LENGTH_LONG).show()
        }
    }

    private fun installDownloadedUpdate() {
        val id = updatePrefs.getLong("download_id", -1L)
        if (id == -1L || !updatePrefs.getBoolean("download_ready", false)) return

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !packageManager.canRequestPackageInstalls()) {
            AlertDialog.Builder(this)
                .setTitle("Allow DCT Cinema updates")
                .setMessage("Android needs permission to install updates downloaded by DCT Cinema. Allow installs for this app on the next screen, then return here.")
                .setPositiveButton("Open Settings") { _, _ ->
                    val settingsIntent = Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:$packageName")
                    )
                    try { startActivity(settingsIntent) } catch (_: Exception) {
                        Toast.makeText(this, "Please allow installing unknown apps for DCT Cinema in Android settings.", Toast.LENGTH_LONG).show()
                    }
                }
                .setNegativeButton("Not now", null)
                .show()
            return
        }

        try {
            val manager = getSystemService(DOWNLOAD_SERVICE) as DownloadManager
            val apkUri = manager.getUriForDownloadedFile(id)
                ?: throw IllegalStateException("Downloaded APK is unavailable")
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(apkUri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(installIntent)
        } catch (_: Exception) {
            Toast.makeText(this, "Could not open the Android installer. Please try the download notification.", Toast.LENGTH_LONG).show()
        }
    }

    override fun onResume() {
        super.onResume()
        if (updatePrefs.getBoolean("download_ready", false)) {
            mainHandler.postDelayed({ installDownloadedUpdate() }, 350)
        }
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

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: android.webkit.WebResourceError) {
                super.onReceivedError(view, request, error)
                if (request.isForMainFrame) {
                    firstPageFinished = true
                    scheduleSplashReveal()
                }
            }

            override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, errorResponse: android.webkit.WebResourceResponse) {
                super.onReceivedHttpError(view, request, errorResponse)
                if (request.isForMainFrame) {
                    firstPageFinished = true
                    scheduleSplashReveal()
                }
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onShowFileChooser(view: WebView, callback: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean {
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
        splashOverlay.animate().alpha(0f).setDuration(420L).withEndAction {
            (splashOverlay.parent as? android.view.ViewGroup)?.removeView(splashOverlay)
        }.start()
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
        if (updateReceiverRegistered) {
            try { unregisterReceiver(downloadReceiver) } catch (_: Exception) {}
        }
        if (::webView.isInitialized) webView.destroy()
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (::webView.isInitialized && webView.canGoBack()) webView.goBack() else super.onBackPressed()
    }
}
