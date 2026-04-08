package com.jannatfashion.app

import android.annotation.SuppressLint
import android.app.DownloadManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.util.TypedValue
import android.view.View
import android.webkit.CookieManager
import android.webkit.DownloadListener
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.SslErrorHandler
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private lateinit var swipeRefresh: SwipeRefreshLayout
    private lateinit var progressBar: ProgressBar
    private lateinit var errorContainer: LinearLayout
    private lateinit var errorTitle: TextView
    private lateinit var errorMessage: TextView
    private lateinit var retryButton: Button

    private var fileChooserCallback: ValueCallback<Array<Uri>>? = null
    private var allowPullToRefresh = false

    private val filePicker =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val callback = fileChooserCallback ?: return@registerForActivityResult
            val uris = WebChromeClient.FileChooserParams.parseResult(result.resultCode, result.data)
            callback.onReceiveValue(uris)
            fileChooserCallback = null
        }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        bindViews()
        configureWebView()
        configureBackNavigation()

        if (savedInstanceState == null) {
            loadHome()
        } else {
            webView.restoreState(savedInstanceState)
        }
    }

    private fun bindViews() {
        webView = findViewById(R.id.webview)
        swipeRefresh = findViewById(R.id.swipe_refresh)
        progressBar = findViewById(R.id.progress_bar)
        errorContainer = findViewById(R.id.error_container)
        errorTitle = findViewById(R.id.error_title)
        errorMessage = findViewById(R.id.error_message)
        retryButton = findViewById(R.id.retry_button)

        swipeRefresh.setColorSchemeResources(R.color.brand)
        swipeRefresh.setDistanceToTriggerSync(dpToPx(140))
        swipeRefresh.setOnChildScrollUpCallback { _, _ ->
            !canUsePullToRefresh()
        }
        swipeRefresh.setOnRefreshListener {
            if (canUsePullToRefresh()) {
                webView.reload()
            } else {
                swipeRefresh.isRefreshing = false
            }
        }
        retryButton.setOnClickListener {
            hideError()
            loadHome()
        }

        updatePullToRefresh(false)
    }

    private fun configureBackNavigation() {
        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (webView.canGoBack()) {
                        webView.goBack()
                    } else {
                        finish()
                    }
                }
            },
        )
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun configureWebView() {
        with(webView.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            allowFileAccess = true
            allowContentAccess = true
            loadWithOverviewMode = true
            useWideViewPort = true
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            mediaPlaybackRequiresUserGesture = false
            userAgentString = "$userAgentString ${BuildConfig.APP_NAME}/1.0"
        }

        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true)

        webView.isVerticalScrollBarEnabled = false
        webView.isHorizontalScrollBarEnabled = false
        webView.addJavascriptInterface(PullToRefreshBridge(), "AndroidPullRefresh")
        webView.setOnScrollChangeListener { _, _, _, _, _ ->
            syncPullToRefreshState()
        }
        webView.webChromeClient = AppChromeClient()
        webView.webViewClient = AppWebViewClient()
        webView.setDownloadListener(createDownloadListener())
    }

    private fun loadHome() {
        webView.loadUrl(BuildConfig.START_URL)
    }

    private fun canUsePullToRefresh(): Boolean {
        return allowPullToRefresh &&
            errorContainer.visibility != View.VISIBLE &&
            !webView.canScrollVertically(-1)
    }

    private fun updatePullToRefresh(allowed: Boolean) {
        allowPullToRefresh = allowed
        swipeRefresh.isEnabled = swipeRefresh.isRefreshing || canUsePullToRefresh()
    }

    private fun syncPullToRefreshState() {
        updatePullToRefresh(allowPullToRefresh)
    }

    private fun injectPullToRefreshGuard() {
        val script =
            """
            (function() {
              if (window.__androidPullRefreshGuardInstalled) {
                if (window.AndroidPullRefresh && typeof window.AndroidPullRefresh.setEnabled === 'function') {
                  const root = document.scrollingElement || document.documentElement || document.body;
                  const atTop = !root || root.scrollTop <= 0;
                  window.AndroidPullRefresh.setEnabled(atTop);
                }
                return;
              }

              window.__androidPullRefreshGuardInstalled = true;

              function rootScroller() {
                return document.scrollingElement || document.documentElement || document.body;
              }

              function isPageAtTop() {
                const root = rootScroller();
                return !root || root.scrollTop <= 0;
              }

              function isNestedScrollable(element) {
                let current = element;
                while (current && current !== document.body && current !== document.documentElement) {
                  const style = window.getComputedStyle(current);
                  const overflowY = style.overflowY;
                  const canScroll = current.scrollHeight > current.clientHeight + 4;
                  if (canScroll && (overflowY === 'auto' || overflowY === 'scroll' || overflowY === 'overlay')) {
                    return true;
                  }
                  current = current.parentElement;
                }
                return false;
              }

              function setEnabled(enabled) {
                if (window.AndroidPullRefresh && typeof window.AndroidPullRefresh.setEnabled === 'function') {
                  window.AndroidPullRefresh.setEnabled(Boolean(enabled));
                }
              }

              function syncFromTouch(event) {
                if (!event.touches || !event.touches.length) {
                  setEnabled(isPageAtTop());
                  return;
                }

                const touch = event.touches[0];
                const target = document.elementFromPoint(touch.clientX, touch.clientY);
                setEnabled(isPageAtTop() && !isNestedScrollable(target));
              }

              document.addEventListener('touchstart', syncFromTouch, { passive: true });
              document.addEventListener('touchend', function() {
                setEnabled(isPageAtTop());
              }, { passive: true });
              document.addEventListener('touchcancel', function() {
                setEnabled(isPageAtTop());
              }, { passive: true });
              window.addEventListener('scroll', function() {
                setEnabled(isPageAtTop());
              }, { passive: true });

              setEnabled(isPageAtTop());
            })();
            """.trimIndent()

        webView.evaluateJavascript(script, null)
    }

    private fun dpToPx(dp: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            dp.toFloat(),
            resources.displayMetrics,
        ).toInt()
    }

    private fun showError(title: String, message: String) {
        errorTitle.text = title
        errorMessage.text = message
        errorContainer.visibility = View.VISIBLE
        webView.visibility = View.GONE
        swipeRefresh.isRefreshing = false
        progressBar.visibility = View.GONE
        updatePullToRefresh(false)
    }

    private fun hideError() {
        errorContainer.visibility = View.GONE
        webView.visibility = View.VISIBLE
        syncPullToRefreshState()
    }

    private fun createDownloadListener(): DownloadListener {
        return DownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
            val request = DownloadManager.Request(Uri.parse(url)).apply {
                setMimeType(mimeType)
                addRequestHeader("User-Agent", userAgent)
                setDescription(getString(R.string.download_started))
                setTitle(URLUtil.guessFileName(url, contentDisposition, mimeType))
                setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                setDestinationInExternalPublicDir(
                    Environment.DIRECTORY_DOWNLOADS,
                    URLUtil.guessFileName(url, contentDisposition, mimeType),
                )
            }

            val manager = getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            manager.enqueue(request)
        }
    }

    private fun launchExternalIntent(uri: Uri): Boolean {
        return try {
            startActivity(Intent(Intent.ACTION_VIEW, uri))
            true
        } catch (_: ActivityNotFoundException) {
            false
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        webView.saveState(outState)
    }

    override fun onDestroy() {
        fileChooserCallback?.onReceiveValue(null)
        fileChooserCallback = null
        webView.destroy()
        super.onDestroy()
    }

    private inner class AppChromeClient : WebChromeClient() {
        override fun onProgressChanged(view: WebView?, newProgress: Int) {
            progressBar.progress = newProgress
            progressBar.visibility = if (newProgress in 1..99) View.VISIBLE else View.GONE
            if (newProgress == 100) {
                swipeRefresh.isRefreshing = false
            }
        }

        override fun onPermissionRequest(request: PermissionRequest?) {
            request?.grant(request.resources)
        }

        override fun onShowFileChooser(
            webView: WebView?,
            filePathCallback: ValueCallback<Array<Uri>>?,
            fileChooserParams: FileChooserParams?,
        ): Boolean {
            fileChooserCallback?.onReceiveValue(null)
            fileChooserCallback = filePathCallback

            val chooserIntent = fileChooserParams?.createIntent() ?: Intent(Intent.ACTION_GET_CONTENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
            }

            return try {
                filePicker.launch(chooserIntent)
                true
            } catch (_: ActivityNotFoundException) {
                fileChooserCallback = null
                false
            }
        }
    }

    private inner class PullToRefreshBridge {
        @JavascriptInterface
        fun setEnabled(enabled: Boolean) {
            runOnUiThread {
                updatePullToRefresh(enabled)
            }
        }
    }

    private inner class AppWebViewClient : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
            val uri = request?.url ?: return false
            val scheme = uri.scheme.orEmpty()
            return when {
                scheme == "http" || scheme == "https" -> false
                scheme == "intent" -> {
                    try {
                        val intent = Intent.parseUri(uri.toString(), Intent.URI_INTENT_SCHEME)
                        startActivity(intent)
                        true
                    } catch (_: Exception) {
                        false
                    }
                }
                else -> launchExternalIntent(uri)
            }
        }

        override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
            super.onPageStarted(view, url, favicon)
            hideError()
            progressBar.visibility = View.VISIBLE
            updatePullToRefresh(false)
        }

        override fun onPageFinished(view: WebView?, url: String?) {
            super.onPageFinished(view, url)
            swipeRefresh.isRefreshing = false
            progressBar.visibility = View.GONE
            updatePullToRefresh(!webView.canScrollVertically(-1))
            injectPullToRefreshGuard()
        }

        override fun onReceivedError(
            view: WebView?,
            request: WebResourceRequest?,
            error: WebResourceError?,
        ) {
            super.onReceivedError(view, request, error)
            if (request?.isForMainFrame == true) {
                showError(
                    title = getString(R.string.error_title),
                    message = error?.description?.toString() ?: getString(R.string.error_message_default),
                )
            }
        }

        override fun onReceivedHttpError(
            view: WebView?,
            request: WebResourceRequest?,
            errorResponse: WebResourceResponse?,
        ) {
            super.onReceivedHttpError(view, request, errorResponse)
            if (request?.isForMainFrame == true) {
                showError(
                    title = getString(R.string.error_http_title, errorResponse?.statusCode ?: 0),
                    message = getString(R.string.error_http_message),
                )
            }
        }

        override fun onReceivedSslError(
            view: WebView?,
            handler: SslErrorHandler,
            error: android.net.http.SslError?,
        ) {
            if (BuildConfig.ALLOW_INSECURE_SSL) {
                handler.proceed()
                return
            }

            handler.cancel()
            showError(
                title = getString(R.string.error_ssl_title),
                message = getString(R.string.error_ssl_message),
            )
        }
    }
}
