// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.metrolist.music.wavy

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.metrolist.innertube.YouTube
import com.metrolist.innertube.models.PlaylistItem
import com.metrolist.innertube.utils.completed
import com.metrolist.innertube.utils.parseCookieString
import com.metrolist.music.R
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject

/**
 * Sign in with Google for YouTube Music. The session never leaves this phone: the cookie is encrypted with
 * TokenVault (Android Keystore), stored per Wavy account, and is never synced or uploaded anywhere.
 */
object YtAuth {
    var connected by mutableStateOf(false); private set
    var accountName by mutableStateOf(""); private set
    var accountEmail by mutableStateOf(""); private set
    var epoch by mutableIntStateOf(0); private set
    private var restoredFor: String? = null

    private fun k(s: String) = "yt_" + s + "_" + Api.uid

    /** Applies the stored session for the active Wavy account. No-ops until the signed-in account changes. */
    fun restore() {
        if (restoredFor == Api.uid) return
        restoredFor = Api.uid
        val c = TokenVault.dec(S.s(k("cookie"), ""))
        if (c.isEmpty()) { applyLive(null, "", "", "0"); return }
        applyLive(c, S.s(k("vd"), ""), S.s(k("ds"), ""), S.s(k("au"), "0"))
        accountName = S.s(k("name"), ""); accountEmail = S.s(k("email"), "")
        connected = true; epoch++
    }

    private fun applyLive(c: String?, vd: String, ds: String, au: String) {
        YouTube.cookie = c?.ifBlank { null }
        YouTube.visitorData = vd.ifBlank { null }
        YouTube.dataSyncId = ds.ifBlank { null }
        YouTube.authUser = au.ifBlank { "0" }
        if (c == null) { connected = false; accountName = ""; accountEmail = "" }
    }

    fun onSignedIn(cookie: String, vd: String, ds: String, au: String, name: String, email: String) {
        S.put(k("cookie"), TokenVault.enc(cookie))
        S.put(k("vd"), vd); S.put(k("ds"), ds); S.put(k("au"), au)
        S.put(k("name"), name); S.put(k("email"), email)
        restoredFor = Api.uid
        applyLive(cookie, vd, ds, au)
        accountName = name; accountEmail = email
        connected = true; epoch++
    }

    /** Disconnects YouTube for the active Wavy account and signs the in-app browser out of Google. */
    fun signOut() {
        S.removeSettings { it.startsWith("yt_") && it.endsWith("_" + Api.uid) }
        try { CookieManager.getInstance().removeAllCookies(null); CookieManager.getInstance().flush() } catch (_: Exception) { }
        applyLive(null, "", "", "0")
        epoch++
    }

    fun cachedPlaylists(): List<SavedPlaylist> = try {
        val a = JSONArray(S.s(k("pl"), "[]"))
        (0 until a.length()).map { a.getJSONObject(it) }.map {
            SavedPlaylist(it.getString("id"), it.getString("name"), it.optString("cover").takeIf(String::isNotBlank), it.optString("count").takeIf(String::isNotBlank))
        }
    } catch (_: Exception) { emptyList() }

    /** Every playlist on the signed-in YouTube Music account, including Liked songs. Throws on failure. */
    suspend fun loadPlaylists(): List<SavedPlaylist> = withContext(Dispatchers.IO) {
        val page = YouTube.library("FEmusic_liked_playlists").completed().getOrThrow()
        val out = page.items.filterIsInstance<PlaylistItem>().filter { it.id != "SE" }
            .map { SavedPlaylist(it.id.removePrefix("VL"), it.title, it.thumbnail, it.songCountText) }
        val a = JSONArray()
        out.forEach { a.put(JSONObject().put("id", it.id).put("name", it.name).put("cover", it.cover.orEmpty()).put("count", it.count.orEmpty())) }
        S.put(k("pl"), a.toString())
        out
    }
}

private class YtJsInterface {
    var onVisitorData: ((String?) -> Unit)? = null
    var onDataSyncId: ((String?) -> Unit)? = null
    var onAuthUser: ((String?) -> Unit)? = null
    @JavascriptInterface fun onRetrieveVisitorData(v: String?) { onVisitorData?.invoke(v) }
    @JavascriptInterface fun onRetrieveDataSyncId(v: String?) { onDataSyncId?.invoke(v) }
    @JavascriptInterface fun onRetrieveAuthUser(v: String?) { onAuthUser?.invoke(v) }
}

/** Google sign-in in an embedded browser (same approach as the upstream Metrolist login). The user signs in on
 * Google's own page; we only pick up the YouTube Music session once they land on music.youtube.com. */
@SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
@Composable
fun YtSignInPage(onDone: () -> Unit, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val scope = rememberCoroutineScope()
    val js = remember { YtJsInterface() }
    var web by remember { mutableStateOf<WebView?>(null) }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }

    fun finish(view: WebView?) {
        if (view == null || busy) return
        busy = true
        scope.launch {
            var cookie = ""; var ok = false
            var vd: String? = null; var ds: String? = null; var au = "0"
            for (i in 1..20) {
                cookie = CookieManager.getInstance().getCookie("https://music.youtube.com").orEmpty()
                val vdD = CompletableDeferred<String?>(); val dsD = CompletableDeferred<String?>(); val auD = CompletableDeferred<String?>()
                js.onVisitorData = { if (!vdD.isCompleted) vdD.complete(it) }
                js.onDataSyncId = { if (!dsD.isCompleted) dsD.complete(it) }
                js.onAuthUser = { if (!auD.isCompleted) auD.complete(it) }
                view.loadUrl("javascript:Android.onRetrieveVisitorData(window.yt&&window.yt.config_?window.yt.config_.VISITOR_DATA:null)")
                view.loadUrl("javascript:Android.onRetrieveDataSyncId(window.yt&&window.yt.config_?window.yt.config_.DATASYNC_ID:null)")
                view.loadUrl("javascript:Android.onRetrieveAuthUser(window.yt&&window.yt.config_?String(window.yt.config_.SESSION_INDEX||0):'0')")
                val got = withTimeoutOrNull(1000) { Triple(vdD.await(), dsD.await(), auD.await()) }
                vd = got?.first; ds = got?.second; au = got?.third?.filter(Char::isDigit)?.ifBlank { "0" } ?: "0"
                val map = runCatching { parseCookieString(cookie) }.getOrDefault(emptyMap())
                if ("SAPISID" in map && !vd.isNullOrBlank()) { ok = true; break }
                delay(500)
            }
            if (ok) {
                val dsync = ds?.substringBefore("||").orEmpty()
                YouTube.cookie = cookie; YouTube.visitorData = vd; YouTube.dataSyncId = dsync; YouTube.authUser = au
                val info = withContext(Dispatchers.IO) { YouTube.accountInfo().getOrNull() }
                YtAuth.onSignedIn(cookie, vd.orEmpty(), dsync, au, info?.name ?: "", info?.email ?: "")
                onDone()
            } else { busy = false; failed = true }
        }
    }

    Column(Modifier.fillMaxSize().background(W.Bg)) {
        BackBar("Sign in with Google", onBack)
        if (failed) Row(Modifier.fillMaxWidth().padding(20.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Could not finish sign-in. Check your connection and try again.", Modifier.weight(1f), style = ts(14, color = W.Dim))
            Text("Try again", Modifier.clickable { failed = false; web?.loadUrl("https://accounts.google.com/ServiceLogin?continue=https%3A%2F%2Fmusic.youtube.com") }.padding(10.dp), style = ts(14, FontWeight.SemiBold, W.Pink))
        }
        Box(Modifier.fillMaxWidth().weight(1f)) {
            AndroidView(factory = { c ->
                WebView(c).apply {
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                            val scheme = request.url.scheme
                            if (scheme == "http" || scheme == "https") return false
                            if (scheme == "intent") runCatching {
                                Intent.parseUri(request.url.toString(), Intent.URI_INTENT_SCHEME).apply {
                                    addCategory(Intent.CATEGORY_BROWSABLE); component = null; selector = null
                                }.let(c::startActivity)
                            }
                            return true
                        }
                        override fun onPageFinished(view: WebView, url: String?) {
                            val u = url?.let(Uri::parse)
                            if (u?.scheme == "https" && u.host == "music.youtube.com") finish(view)
                        }
                    }
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    addJavascriptInterface(js, "Android")
                    val cm = CookieManager.getInstance()
                    cm.setAcceptCookie(true)
                    cm.removeAllCookies(null); cm.flush()
                    loadUrl("https://accounts.google.com/ServiceLogin?continue=https%3A%2F%2Fmusic.youtube.com")
                    web = this
                }
            }, modifier = Modifier.fillMaxSize())
            if (busy && !failed) Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator(color = W.Pink)
                Text("Finishing sign-in...", Modifier.padding(top = 14.dp), style = ts(15, color = W.Dim))
            }
        }
        Text("You sign in on Google's own page. Wavy only reads your YouTube Music session and keeps it encrypted on this phone.",
            Modifier.padding(20.dp, 10.dp, 20.dp, 26.dp), style = ts(12, color = W.Dim))
    }
}
