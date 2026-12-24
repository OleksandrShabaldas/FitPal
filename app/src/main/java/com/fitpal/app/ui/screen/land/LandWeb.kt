package com.fitpal.app.ui.screen.land

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.MutableContextWrapper
import android.net.Uri
import android.util.Base64
import android.view.HapticFeedbackConstants
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.fitpal.app.BuildConfig
import com.fitpal.app.R
import com.fitpal.app.data.repository.LandRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.InputStream

/**
 * FitLand's page (`assets/fitland/`) in one WebView that outlives the tab, so coming back to it is instant
 * (docs/redesign/game/spec.md). The page is served from the app itself under Android's reserved asset address; every
 * other address answers with nothing, so the game never touches the network. The page talks through [Bridge]
 * (`host.js`), the app through `window.FitLand`.
 */
class LandWeb(
    private val app: Context,
    private val scope: CoroutineScope,
    private val lands: LandRepository,
    private val onPortrait: () -> Unit
) {
    /** The page has drawn its land. */
    var ready by mutableStateOf(false); private set
    /** The page can't run here (no WebView, no 3D graphics). */
    var dead by mutableStateOf(false); private set
    /** Something is open that Back should close first. */
    var deep by mutableStateOf(false); private set
    /** A fight, a sheet or the skill page: the bottom bar makes room. */
    var full by mutableStateOf(false); private set
    /** Goes up when the view had to be made again (its process died), so the screen picks up the new one. */
    var generation by mutableIntStateOf(0); private set

    var onOpen: (String) -> Unit = {}

    private var view: WebView? = null
    private var held: LandRepository.Held? = null
    /** One write at a time, in the order the page asked for them. */
    private val saving = Mutex()
    private var shown = false
    private var booted = false
    private var calm = false
    private var insets = Triple(0f, 0f, 0f)

    /** The view, ready to be put on screen by [activity]. Null when this phone can't make one. */
    fun attach(activity: Activity, reduceMotion: Boolean): WebView? {
        val v = view ?: runCatching { make() }.getOrNull() ?: run { dead = true; ready = true; return null }
        (v.context as? MutableContextWrapper)?.baseContext = activity
        (v.parent as? ViewGroup)?.removeView(v)
        if (v.url == null || reduceMotion != calm) {
            calm = reduceMotion
            booted = false; ready = false
            v.loadUrl("$ORIGIN/index.html?calm=${if (calm) 1 else 0}")
        }
        return v
    }

    fun show() {
        shown = true
        view?.onResume()
        if (!booted) return
        // A day may have passed, or a meal been logged since. After a restore or a wipe it's another land altogether.
        scope.launch {
            saving.withLock {}
            if (lands.held() != held) boot() else js("FitLand.resume();FitLand.facts(${lands.env().quoted()})")
        }
    }

    fun hide() {
        shown = false
        if (booted) js("FitLand.pause()")
        view?.onPause()
    }

    /** Off the screen: the page stays, the activity it was shown in is let go. */
    fun detach() {
        hide()
        (view?.context as? MutableContextWrapper)?.baseContext = app
    }

    /** Status bar, bottom bar and gesture bar in dp: a CSS pixel in the page is a dp. */
    fun setInsets(top: Float, bar: Float, gesture: Float) {
        insets = Triple(top, bar, gesture)
        if (booted || view != null) js("window.FitLand && FitLand.insets($top,$bar,$gesture)")
    }

    fun back() = js("FitLand.back()")

    /** Start over from scratch after something went wrong. */
    fun retry() { release(); dead = false; ready = false; generation++ }

    fun release() {
        val v = view ?: return
        view = null; booted = false; ready = false; deep = false; full = false
        (v.parent as? ViewGroup)?.removeView(v)
        v.destroy()
    }

    /** Give the memory back when nobody is looking. */
    fun trim() { if (!shown) release() }

    private suspend fun boot() {
        held = lands.held()
        val o = lands.open()
        js("FitLand.insets(${insets.first},${insets.second},${insets.third});FitLand.boot(${o.quoted()});" + if (shown) "FitLand.resume()" else "FitLand.pause()")
        booted = true
    }

    private fun js(code: String) { view?.evaluateJavascript(code, null) }

    private fun JSONObject.quoted(): String = JSONObject.quote(toString())

    @SuppressLint("SetJavaScriptEnabled")
    private fun make(): WebView = WebView(MutableContextWrapper(app)).apply {
        layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        setBackgroundColor(BACKDROP)
        overScrollMode = WebView.OVER_SCROLL_NEVER
        isVerticalScrollBarEnabled = false
        isHorizontalScrollBarEnabled = false
        // A long press belongs to the game, not to text selection.
        isLongClickable = false
        setOnLongClickListener { true }
        settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            setSupportZoom(false)
            // The phone's font size makes the page's text bigger too, but the layout only has room for so much.
            textZoom = (app.resources.configuration.fontScale * 100).toInt().coerceIn(90, 120)
        }
        if (BuildConfig.DEBUG) WebView.setWebContentsDebuggingEnabled(true)
        webViewClient = Client()
        addJavascriptInterface(Bridge(), "FitLandHost")
        view = this
    }

    /** Only the bundled page exists. Nothing is ever loaded from outside. */
    private inner class Client : WebViewClient() {
        override fun shouldInterceptRequest(v: WebView, request: WebResourceRequest): WebResourceResponse = serve(request.url)
        override fun shouldOverrideUrlLoading(v: WebView, request: WebResourceRequest): Boolean = !request.url.toString().startsWith("$ORIGIN/")
        override fun onRenderProcessGone(v: WebView, detail: RenderProcessGoneDetail): Boolean {
            // Out of memory, usually. The state was saved after every change, so a new view carries on.
            if (v === view) { release(); generation++ }
            return true
        }
    }

    private fun serve(url: Uri): WebResourceResponse {
        val path = url.path.orEmpty().removePrefix("/fitland/")
        if (url.scheme != "https" || url.host != HOST || !url.path.orEmpty().startsWith("/fitland/") || ".." in path) return nothing()
        val stream: InputStream? = runCatching {
            when {
                path == "fonts/inter.ttf" -> app.resources.openRawResource(R.font.inter_variable)
                path == "fonts/fraunces.ttf" -> app.resources.openRawResource(R.font.fraunces_variable)
                path.startsWith("land/") -> path.removePrefix("land/").removeSuffix(".jpg").toIntOrNull()?.let { lands.finishedPicture(it).takeIf { f -> f.exists() }?.inputStream() }
                else -> app.assets.open("fitland/$path")
            }
        }.getOrNull()
        val type = when (path.substringAfterLast('.')) {
            "html" -> "text/html"; "js" -> "text/javascript"; "css" -> "text/css"; "ttf" -> "font/ttf"; "jpg" -> "image/jpeg"; else -> "application/octet-stream"
        }
        return if (stream == null) nothing() else WebResourceResponse(type, if (type.startsWith("text")) "utf-8" else null, stream)
    }

    private fun nothing() = WebResourceResponse("text/plain", "utf-8", 404, "Not here", emptyMap(), ByteArrayInputStream(ByteArray(0)))

    /** What the page can ask of the app. These run on the WebView's own thread. */
    private inner class Bridge {
        @JavascriptInterface fun ready() { scope.launch { boot() } }

        @JavascriptInterface fun save(state: String) { scope.launch { saving.withLock { held = lands.save(held, state) } } }

        @JavascriptInterface fun archive(state: String, picture: String?) {
            scope.launch { saving.withLock { lands.finish(held, state, decode(picture)); held = null } }
        }

        @JavascriptInterface fun picture(data: String) { scope.launch { decode(data)?.let { lands.savePortrait(it); onPortrait() } } }

        @JavascriptInterface fun quest(ask: String) {
            scope.launch { runCatching { JSONObject(ask) }.getOrNull()?.let { lands.writeStory(it) }?.let { js("FitLand.story(${it.quoted()})") } }
        }

        @JavascriptInterface fun state(json: String) {
            scope.launch {
                val o = runCatching { JSONObject(json) }.getOrNull() ?: return@launch
                if (o.optInt("dead") == 1) dead = true
                if (o.optInt("ready") == 1) ready = true
                deep = o.optBoolean("deep"); full = o.optBoolean("full")
            }
        }

        @JavascriptInterface fun go(where: String) { scope.launch(Dispatchers.Main) { onOpen(where) } }

        @JavascriptInterface fun buzz(ms: Int) {
            scope.launch(Dispatchers.Main) {
                view?.performHapticFeedback(if (ms < 10) HapticFeedbackConstants.CLOCK_TICK else if (ms < 30) HapticFeedbackConstants.VIRTUAL_KEY else HapticFeedbackConstants.LONG_PRESS)
            }
        }
    }

    private fun decode(data: String?): ByteArray? = data?.substringAfter("base64,", "")?.takeIf { it.isNotEmpty() }?.let { runCatching { Base64.decode(it, Base64.DEFAULT) }.getOrNull() }

    companion object {
        /** The address Android sets aside for content an app serves itself; it never resolves on the internet. */
        private const val HOST = "appassets.androidplatform.net"
        private const val ORIGIN = "https://$HOST/fitland"
        /** The top of the page's sky, so nothing flashes while it loads. */
        const val BACKDROP = 0xFF2F2547.toInt()
    }
}
