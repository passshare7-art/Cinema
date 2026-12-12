package com.dctcinema

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.DownloadManager
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import android.webkit.JavascriptInterface
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

class MainActivity : Activity() {
    private lateinit var webView: WebView
    private var vaultBiometrics: VaultBiometrics? = null
    private var fileCallback: ValueCallback<Array<Uri>>? = null
    private val fileRequest = 1001
    private val siteUrl = "https://passshare7-art.github.io/Cinema/"
    private val mainHandler = Handler(Looper.getMainLooper())
    private val updatePrefs by lazy { getSharedPreferences("dct_updates", MODE_PRIVATE) }
    private var updateReceiverRegistered = false
    private var pendingMovieAlert: String? = null
    private var pendingMovieOpenId: String? = null
    private val notificationPermissionRequest = 2107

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
        setContentView(root)
        pendingMovieOpenId = intent?.getStringExtra("dct_alert_movie_id")
        MovieReleaseAlertReceiver.createNotificationChannel(this)

        registerUpdateReceiver()
        configureWebView()
        // Remove the previous hosted page from WebView cache so the app loads the latest site.
        webView.clearCache(true)
        if (savedInstanceState == null) {
            webView.loadUrl(siteUrl)
        } else {
            val restored = webView.restoreState(savedInstanceState)
            if (restored == null) webView.loadUrl(siteUrl)
        }

        // Check quietly in the background; only show a dialog when a newer release exists.
        checkForAppUpdate()
    }

    private inner class DctAlertBridge {
        @JavascriptInterface
        fun scheduleAlert(payload: String): String {
            if (Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                pendingMovieAlert = payload
                mainHandler.post {
                    if (!isFinishing && !isDestroyed) {
                        requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), notificationPermissionRequest)
                    }
                }
                return "permission_requested"
            }
            return try { MovieAlertScheduler.schedule(this@MainActivity, JSONObject(payload)) }
            catch (_: Exception) { "invalid" }
        }

        @JavascriptInterface
        fun cancelAlert(key: String): String {
            MovieAlertScheduler.cancel(this@MainActivity, key)
            return "cancelled"
        }
    }

    private fun openPendingMovieAlert() {
        val movieId = pendingMovieOpenId ?: return
        pendingMovieOpenId = null
        val quotedId = JSONObject.quote(movieId)
        mainHandler.postDelayed({
            if (::webView.isInitialized && !isFinishing && !isDestroyed) {
                webView.evaluateJavascript(
                    "if(window.dctOpenCalendarMovie){window.dctOpenCalendarMovie($quotedId);}else{window.__dctPendingAlertMovie=$quotedId;}",
                    null
                )
            }
        }, 350)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        pendingMovieOpenId = intent.getStringExtra("dct_alert_movie_id")
        openPendingMovieAlert()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != notificationPermissionRequest) return
        val payload = pendingMovieAlert ?: return
        pendingMovieAlert = null
        val data = try { JSONObject(payload) } catch (_: Exception) { JSONObject() }
        val key = data.optString("key")
        val granted = grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED
        val result = if (granted) MovieAlertScheduler.schedule(this, data) else "denied"
        val success = result == "scheduled"
        val message = when {
            success -> "Notifications allowed. Your movie reminder is set."
            !granted -> "Notification permission was not granted. The movie alert is off."
            result == "past" -> "The reminder time has already passed."
            else -> "Could not schedule this movie reminder."
        }
        val script = "if(window.dctNativeAlertResult){window.dctNativeAlertResult(" + success + "," + JSONObject.quote(message) + "," + JSONObject.quote(key) + ");}"
        if (::webView.isInitialized) webView.post { webView.evaluateJavascript(script, null) }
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
        webView.addJavascriptInterface(DctAlertBridge(), "DCTAlerts")
        vaultBiometrics = VaultBiometrics(this, webView).also { it.install() }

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
                if (url.startsWith(siteUrl)) openPendingMovieAlert()
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: android.webkit.WebResourceError) {
                super.onReceivedError(view, request, error)
                if (request.isForMainFrame) {
                }
            }

            override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, errorResponse: android.webkit.WebResourceResponse) {
                super.onReceivedHttpError(view, request, errorResponse)
                if (request.isForMainFrame) {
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
        vaultBiometrics?.cancel()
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
