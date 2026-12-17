package app.geckopresence.host

import android.annotation.SuppressLint
import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.http.SslError
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.SslErrorHandler
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import app.geckopresence.host.core.DiscordSessionImportDecoder

/**
 * Discord web-session import. The user signs in at discord.com, then presses Import.
 * Not OAuth2. No JavaScript-to-native bridge; the fixed script below is evaluated only on user action.
 */
class DiscordLoginActivity : Activity() {
    private var webView: WebView? = null
    private var importButton: Button? = null
    private var statusView: TextView? = null
    private val handler = Handler(Looper.getMainLooper())
    private var importInProgress = false
    private var closed = false
    private var attempt = 0

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility =
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION

        if (!DiscordWebViewIsolation.isAvailable()) {
            Toast.makeText(this, "Secure sign-in unavailable: WebView isolation could not be set up.", Toast.LENGTH_LONG).show()
            setResult(RESULT_CANCELED)
            finish()
            return
        }
        // Mark before any session data can exist so a killed process still gets cleaned up later.
        DiscordWebSessionCleanup.markCleanupRequired(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            filterTouchesWhenObscured = true
            setBackgroundColor(getColor(R.color.app_background))
            setOnApplyWindowInsetsListener { view, insets ->
                val systemInsets = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                    val bars = insets.getInsets(android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.displayCutout())
                    intArrayOf(bars.left, bars.top, bars.right, bars.bottom)
                } else {
                    @Suppress("DEPRECATION")
                    intArrayOf(
                        insets.systemWindowInsetLeft,
                        insets.systemWindowInsetTop,
                        insets.systemWindowInsetRight,
                        insets.systemWindowInsetBottom,
                    )
                }
                val imeBottom = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                    insets.getInsets(android.view.WindowInsets.Type.ime()).bottom
                } else 0
                view.setPadding(systemInsets[0], systemInsets[1], systemInsets[2], maxOf(systemInsets[3], imeBottom))
                insets
            }
        }
        val web = WebView(this).apply {
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                allowFileAccess = false
                allowContentAccess = false
                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                cacheMode = WebSettings.LOAD_NO_CACHE
            }
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                    request.isForMainFrame && !isDiscordHost(request.url.scheme, request.url.host)

                // Discord is a SPA: route changes after login do not trigger onPageFinished.
                override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
                    updateImportAvailability(url)
                }

                override fun onPageFinished(view: WebView, url: String?) {
                    updateImportAvailability(url)
                }

                override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
                    handler.cancel()
                }
            }
        }
        val intro = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(20), dp(16), dp(20), dp(16))
        }
        intro.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_gecko_mark)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, LinearLayout.LayoutParams(dp(32), dp(32)).apply { marginEnd = dp(12) })
        val introText = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        introText.addView(TextView(this).apply {
            text = "Sign in to Discord"
            setTextColor(getColor(R.color.app_text))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            typeface = android.graphics.Typeface.create("sans-serif-condensed", android.graphics.Typeface.BOLD)
        })
        introText.addView(TextView(this).apply {
            text = "Private browser · import only when you choose"
            setTextColor(getColor(R.color.app_text_muted))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(4)
        })
        intro.addView(introText)
        root.addView(intro)

        webView = web
        root.addView(web, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        statusView = TextView(this).apply {
            text = "Not OAuth2. The imported session is a bearer credential with broad account access. Use only your own account on a trusted device. Sign in, then tap Import."
            setTextColor(getColor(R.color.app_text_secondary))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding(dp(16), dp(12), dp(16), dp(12))
            background = GradientDrawable().apply {
                setColor(getColor(R.color.app_surface))
                cornerRadius = dp(16).toFloat()
            }
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        root.addView(statusView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            setMargins(dp(16), dp(12), dp(16), dp(8))
        })

        importButton = Button(this).apply {
            text = "Import session to this device"
            isAllCaps = false
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            minHeight = dp(52)
            setPadding(dp(16), dp(8), dp(16), dp(8))
            setTextColor(ColorStateList.valueOf(getColor(R.color.app_background)))
            backgroundTintList = ColorStateList.valueOf(getColor(R.color.app_accent))
            isEnabled = false
            setOnClickListener { startImport() }
        }
        root.addView(importButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            setMargins(dp(16), 0, dp(16), dp(4))
        })
        root.addView(Button(this).apply {
            text = "Cancel"
            isAllCaps = false
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            minHeight = dp(48)
            backgroundTintList = ColorStateList.valueOf(getColor(R.color.app_surface_raised))
            setTextColor(getColor(R.color.app_text))
            setOnClickListener {
                setResult(RESULT_CANCELED)
                finish()
            }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            setMargins(dp(16), 0, dp(16), dp(12))
        })
        setContentView(root)
        web.loadUrl(LOGIN_URL)
    }

    private fun updateImportAvailability(url: String?) {
        if (closed || importInProgress) return
        val uri = url?.let { runCatching { android.net.Uri.parse(it) }.getOrNull() } ?: return
        val path = uri.path.orEmpty()
        val onLoggedInRoute = isDiscordHost(uri.scheme, uri.host) &&
            path.isNotEmpty() && path != "/" &&
            !path.startsWith("/login") && !path.startsWith("/register")
        importButton?.isEnabled = onLoggedInRoute
    }

    private fun startImport() {
        if (importInProgress || closed) return
        importInProgress = true
        importButton?.isEnabled = false
        attempt = 0
        updateStatus("Reading Discord session…")
        readSession()
    }

    /** The session can appear in storage after the page has loaded, so retry for a bounded time. */
    private fun readSession() {
        val web = webView ?: return
        attempt++
        web.evaluateJavascript(READ_SCRIPT) { result ->
            if (closed) return@evaluateJavascript
            val raw = result?.trim()
            if (raw.isNullOrEmpty() || raw == "null") {
                if (attempt < MAX_ATTEMPTS) {
                    handler.postDelayed({ if (!closed) readSession() }, RETRY_DELAY_MS)
                } else {
                    fail("No Discord session found after ${MAX_ATTEMPTS * RETRY_DELAY_MS / 1000}s. Make sure sign-in finished and Discord fully loaded, then press Import again.")
                }
                return@evaluateJavascript
            }
            val token = DiscordSessionImportDecoder.decodeJavascriptResult(raw)
            if (token == null) {
                fail("A session value was found but its format was rejected. Nothing was stored.")
                return@evaluateJavascript
            }
            try {
                DiscordCredentialVault.save(this, token)
                setResult(RESULT_OK)
                finish()
            } catch (_: IllegalArgumentException) {
                fail("The credential format was rejected. Nothing was stored.")
            } catch (e: Exception) {
                fail("Android Keystore could not store the credential. Nothing was imported. (${e.javaClass.simpleName}${e.cause?.let { "/" + it.javaClass.simpleName } ?: ""})")
            }
        }
    }

    private fun fail(message: String) {
        importInProgress = false
        updateStatus(message)
        updateImportAvailability(webView?.url)
    }

    private fun updateStatus(message: String) {
        statusView?.text = message
    }

    override fun onDestroy() {
        closed = true
        handler.removeCallbacksAndMessages(null)
        webView?.let {
            it.stopLoading()
            it.loadUrl("about:blank")
            (it.parent as? ViewGroup)?.removeView(it)
            it.destroy()
        }
        webView = null
        importButton = null
        statusView = null
        if (DiscordWebViewIsolation.isAvailable()) DiscordWebSessionCleanup.clear(applicationContext)
        super.onDestroy()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun isDiscordHost(scheme: String?, host: String?): Boolean =
        scheme == "https" && (host == "discord.com" || host == "www.discord.com")

    private companion object {
        const val LOGIN_URL = "https://discord.com/login"
        const val MAX_ATTEMPTS = 16
        const val RETRY_DELAY_MS = 500L

        // Reads the session via a throwaway iframe (the page's own window.localStorage may be removed)
        // and returns it base64-encoded; DiscordSessionImportDecoder decodes and validates it.
        const val READ_SCRIPT =
            "(function(){try{var f=document.createElement('iframe');f.style.display='none';" +
                "document.body.appendChild(f);var s=null;" +
                "try{s=f.contentWindow.localStorage.getItem('token')}catch(e){}" +
                "document.body.removeChild(f);if(!s)return null;" +
                "try{var p=JSON.parse(s);if(typeof p==='string')s=p}catch(e){}" +
                "return btoa(s)}catch(e){return null}})()"
    }
}
