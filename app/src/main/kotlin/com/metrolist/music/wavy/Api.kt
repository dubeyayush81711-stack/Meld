// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.TimeUnit

class ApiError(message: String, val code: Int = 0) : Exception(message)

/** Supabase client. Email+password auth (GoTrue) and PostgREST/RPC calls with the user's JWT. */
object Api {
    const val URL = "https://jzamdwqmvvywxcjwodwy.supabase.co"
    const val KEY = "sb_publishable_u7PeU6BAAGe-sRZfJxdKBQ_Ys2j8KAC"
    private val JSON = "application/json".toMediaType()
    private val http = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()
    private var prefs: android.content.SharedPreferences? = null

    var access: String = ""; private set
    private var refresh: String = ""
    var uid: String = ""; private set
    var email: String = ""; private set
    val signedIn get() = refresh.isNotEmpty()

    private var processStarted = false
    private val refreshLock = kotlinx.coroutines.sync.Mutex()

    private fun clearSession(p: android.content.SharedPreferences) {
        val rem = p.getBoolean("remember", true)
        p.edit().clear().putBoolean("remember", rem).apply()
    }

    fun init(ctx: Context) {
        val p = ctx.applicationContext.getSharedPreferences("wavy_session", Context.MODE_PRIVATE); prefs = p
        // Only a brand-new process can mean "the app was closed". An activity re-create (rotate, dark mode, language) must not log the user out.
        if (!processStarted) {
            processStarted = true
            if (!p.getBoolean("remember", true) && p.getBoolean("cold", false)) clearSession(p)
        }
        access = TokenVault.dec(p.getString("a", "") ?: ""); refresh = TokenVault.dec(p.getString("r", "") ?: "")
        if (access.isNotEmpty() && !(p.getString("a", "") ?: "").startsWith("enc:")) p.edit().putString("a", TokenVault.enc(access)).putString("r", TokenVault.enc(refresh)).apply()
        uid = p.getString("uid", "") ?: ""; email = p.getString("email", "") ?: ""
        p.edit().putBoolean("cold", true).apply()
    }

    fun setRemember(v: Boolean) { prefs?.edit()?.putBoolean("remember", v)?.apply() }
    fun remember() = prefs?.getBoolean("remember", true) ?: true

    /** Everything the previous user taught this phone (history, taste, caches, language choice) must not reach the next account. */
    fun wipeUserData() {
        try { S.clearPrefix("taste_v1", "profile_name_cache", "played_hist", "recent_tracks_", "feed_cache_", "home_feed_cache_", "liked_", "hide_", "follow_", "fname_", "fthumb_", "feed_langs"); TasteProfile.reset(); Played.reset(); Recent.reset(); PlayCount.reset() } catch (e: Exception) { }
    }

    fun signOut() {
        SettingsSync.onSignOut()
        access = ""; refresh = ""; uid = ""; email = ""
        prefs?.let { clearSession(it) }
    }

    private fun saveSession(j: JSONObject) {
        access = j.getString("access_token"); refresh = j.getString("refresh_token")
        val u = j.optJSONObject("user"); if (u != null) { val nid = u.optString("id"); val prev = S.s("pend_last_uid", ""); if (nid.isNotEmpty()) {
            // A guest who signs in keeps what he did on this phone: the history, likes and sets he made as a guest are
            // merged into the account, never wiped (Ayush, Dec 14). Only a different real account clears the phone.
            val fromGuest = S.b("guest_mode", false)
            if (!fromGuest && ((prev.isNotEmpty() && nid != prev) || (prev.isEmpty() && S.s("my_langs_" + nid).isEmpty()))) wipeUserData()
            if (fromGuest) { S.put("guest_mode", false); S.put("guest_merged", true) }
            S.put("pend_last_uid", nid) } }
        if (u != null) { uid = u.optString("id"); email = u.optString("email"); val md = u.optJSONObject("user_metadata"); val fn = md?.optString("full_name").orEmpty().ifBlank { md?.optString("name").orEmpty() }; if (fn.isNotBlank()) S.put("sess_name", fn) else if (u.optString("id") != S.s("sess_name_uid", "")) S.put("sess_name", ""); S.put("sess_name_uid", u.optString("id")) }
        prefs?.edit()?.putString("a", TokenVault.enc(access))?.putString("r", TokenVault.enc(refresh))?.putString("uid", uid)?.putString("email", email)?.apply()
    }

    private fun errText(body: String, code: Int): String = try {
        val j = JSONObject(body)
        listOf("msg", "error_description", "message", "error").map { j.optString(it) }.firstOrNull { it.isNotBlank() } ?: "Error $code"
    } catch (e: Exception) { if (body.isNotBlank() && body.length < 200) body else "Error $code" }

    private suspend fun exec(b: Request.Builder, authed: Boolean): String = withContext(Dispatchers.IO) {
        var usedAccess = access
        suspend fun once(): Pair<Int, String> {
            usedAccess = access
            val rb = b.build().newBuilder().header("apikey", KEY)
                .header("Authorization", "Bearer " + (if (authed && access.isNotEmpty()) access else KEY)).build()
            http.newCall(rb).execute().use { r -> return r.code to (r.body?.string() ?: "") }
        }
        var (code, body) = try { once() } catch (e: java.io.IOException) { throw ApiError("No connection. Check your internet.") }
        if (authed && (code == 401 || (code == 400 && body.contains("JWT")))) {
            if (refreshToken(usedAccess)) { val r = try { once() } catch (e: java.io.IOException) { throw ApiError("No connection. Check your internet.") }; code = r.first; body = r.second }
        }
        if (code !in 200..299) { if (code != 401 && code != 429 && !b.build().url.encodedPath.contains("/functions/") && !b.build().url.encodedPath.contains("/auth/")) ErrorLog.report("network", "HTTP " + code + " " + b.build().method + " " + b.build().url.encodedPath + " " + body.take(120)); throw ApiError(errText(body, code), code) }
        body
    }

    /** One refresh at a time. If another request already refreshed while we waited for the lock, reuse its new token instead of spending the old refresh token again. */
    private suspend fun refreshToken(usedAccess: String): Boolean = refreshLock.withLock {
        if (access.isNotEmpty() && access != usedAccess) return@withLock true
        if (refresh.isEmpty()) return@withLock false
        try {
            val req = Request.Builder().url("$URL/auth/v1/token?grant_type=refresh_token")
                .post(JSONObject().put("refresh_token", refresh).toString().toRequestBody(JSON))
            saveSession(JSONObject(exec(req, false))); true
        } catch (e: ApiError) { if (e.code in 400..403) signOut(); false }
    }

    suspend fun signIn(email: String, pw: String) {
        val req = Request.Builder().url("$URL/auth/v1/token?grant_type=password")
            .post(JSONObject().put("email", email.trim()).put("password", pw).toString().toRequestBody(JSON))
        saveSession(JSONObject(exec(req, false)))
    }

    suspend fun signUp(email: String, pw: String, name: String = "") {
        val body = JSONObject().put("email", email.trim()).put("password", pw)
        if (name.isNotBlank()) body.put("data", JSONObject().put("full_name", name.trim()))
        val req = Request.Builder().url("$URL/auth/v1/signup").post(body.toString().toRequestBody(JSON))
        val j = JSONObject(exec(req, false))
        if (j.has("access_token")) saveSession(j) else signIn(email, pw)
    }

    /** True when an account with this email exists (server function, answers only yes or no). */
    suspend fun emailExists(email: String): Boolean {
        val req = Request.Builder().url("$URL/rest/v1/rpc/wavy_email_exists").post(JSONObject().put("p_email", email.trim()).toString().toRequestBody(JSON))
        return exec(req, false).trim() == "true"
    }

    /** Google sign-in: Supabase redirects back with the session in the link. Stores it and loads the user. */
    suspend fun oauthSession(accessTok: String, refreshTok: String) {
        saveSession(JSONObject().put("access_token", accessTok).put("refresh_token", refreshTok))
        val u = JSONObject(exec(Request.Builder().url("$URL/auth/v1/user").get(), true))
        saveSession(JSONObject().put("access_token", accessTok).put("refresh_token", refreshTok).put("user", u))
    }

    /** Sets a new password for the signed-in user (used after the reset link). */
    suspend fun setPassword(pw: String) {
        exec(Request.Builder().url("$URL/auth/v1/user").put(JSONObject().put("password", pw).toString().toRequestBody(JSON)), true)
    }

    /** PKCE: the phone keeps a secret verifier; the link only carries a one-time code, which is useless to another app without it. */
    private fun pkceChallenge(host: String): String {
        val b = ByteArray(48); java.security.SecureRandom().nextBytes(b)
        val v = android.util.Base64.encodeToString(b, android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP or android.util.Base64.NO_PADDING)
        S.put("pend_verifier_$host", v)
        val h = java.security.MessageDigest.getInstance("SHA-256").digest(v.toByteArray())
        return android.util.Base64.encodeToString(h, android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP or android.util.Base64.NO_PADDING)
    }

    /** Swaps the one-time code from the link for the session. Fails if this phone did not start the flow. */
    suspend fun exchangeCode(host: String, code: String): Pair<String, String> {
        val v = S.s("pend_verifier_$host", ""); if (v.isEmpty()) throw ApiError("no pending sign-in", 400)
        S.put("pend_verifier_$host", "")
        val req = Request.Builder().url("$URL/auth/v1/token?grant_type=pkce").post(JSONObject().put("auth_code", code).put("code_verifier", v).toString().toRequestBody(JSON))
        val j = JSONObject(exec(req, false))
        return j.getString("access_token") to j.getString("refresh_token")
    }

    fun googleUrl(): String { S.put("pend_login", System.currentTimeMillis().toString()); return googleUrl0() }
    private fun googleUrl0(): String = "$URL/auth/v1/authorize?provider=google&flow_type=pkce&code_challenge_method=s256&code_challenge=" + pkceChallenge("login") + "&redirect_to=" + java.net.URLEncoder.encode("com.wavy.app://login", "UTF-8")

    suspend fun recover(email: String) {
        S.put("pend_reset", System.currentTimeMillis().toString())
        val req = Request.Builder().url("$URL/auth/v1/recover?redirect_to=" + java.net.URLEncoder.encode("com.wavy.app://reset", "UTF-8"))
            .post(JSONObject().put("email", email.trim()).put("code_challenge", pkceChallenge("reset")).put("code_challenge_method", "s256").toString().toRequestBody(JSON))
        exec(req, false)
    }

    /** Calls an RPC and returns the parsed JSON (JSONObject, JSONArray or null). */
    suspend fun rpc(fn: String, args: JSONObject = JSONObject()): Any? {
        val req = Request.Builder().url("$URL/rest/v1/rpc/$fn").post(args.toString().toRequestBody(JSON))
        return parse(exec(req, true))
    }

    /** Calls an edge function (AI) with the user's session. */
    suspend fun fn(name: String, body: JSONObject): JSONObject? {
        val req = Request.Builder().url("$URL/functions/v1/$name").post(body.toString().toRequestBody(JSON))
        return parse(exec(req, true)) as? JSONObject
    }

    /** Private storage upload/download with the user session. */
    suspend fun storagePut(bucket: String, path: String, bytes: ByteArray, mime: String) { withContext(Dispatchers.IO) {
        val enc = path.split("/").joinToString("/") { java.net.URLEncoder.encode(it, "UTF-8") }
        val req = Request.Builder().url("$URL/storage/v1/object/$bucket/$enc").header("apikey", KEY).header("Authorization", "Bearer $access").header("x-upsert", "true").post(bytes.toRequestBody(mime.toMediaType())).build()
        http.newCall(req).execute().use { r -> if (!r.isSuccessful) throw ApiError("Upload failed (${r.code})", r.code) }
    } }
    /** Removes every file under a folder prefix. Best effort. */
    suspend fun storageClear(bucket: String, prefix: String) { withContext(Dispatchers.IO) {
        try {
            val lreq = Request.Builder().url("$URL/storage/v1/object/list/$bucket").header("apikey", KEY).header("Authorization", "Bearer $access")
                .post(JSONObject().put("prefix", prefix).put("limit", 500).toString().toRequestBody(JSON)).build()
            val arr = http.newCall(lreq).execute().use { r -> if (r.isSuccessful) org.json.JSONArray(r.body?.string() ?: "[]") else null } ?: return@withContext
            val names = (0 until arr.length()).map { prefix + "/" + arr.getJSONObject(it).optString("name") }
            if (names.isEmpty()) return@withContext
            val dreq = Request.Builder().url("$URL/storage/v1/object/$bucket").header("apikey", KEY).header("Authorization", "Bearer $access")
                .delete(JSONObject().put("prefixes", org.json.JSONArray(names)).toString().toRequestBody(JSON)).build()
            http.newCall(dreq).execute().close()
        } catch (e: Exception) { }
    } }
    suspend fun storageGet(bucket: String, path: String): ByteArray? = withContext(Dispatchers.IO) {
        try {
            val enc = path.split("/").joinToString("/") { java.net.URLEncoder.encode(it, "UTF-8") }
            val req = Request.Builder().url("$URL/storage/v1/object/authenticated/$bucket/$enc").header("apikey", KEY).header("Authorization", "Bearer $access").get().build()
            http.newCall(req).execute().use { r -> if (r.isSuccessful) r.body?.bytes() else null }
        } catch (e: Exception) { null }
    }

    suspend fun get(path: String): Any? = parse(exec(Request.Builder().url("$URL/rest/v1/$path").get(), true))

    /** Raw bytes of a plain public URL (song covers etc), or null. */
    suspend fun urlBytes(url: String): ByteArray? = withContext(Dispatchers.IO) {
        try { http.newCall(Request.Builder().url(url).get().build()).execute().use { r -> if (r.isSuccessful) r.body?.bytes() else null } } catch (e: Exception) { null }
    }

    /** POST that returns the rows the server wrote (needs return=representation). ignoreDuplicates turns a duplicate
     * key into a no-op that returns no rows instead of a 409, which is what a repeated "add to playlist" should be. */
    suspend fun postRows(path: String, body: Any, ignoreDuplicates: Boolean = false): org.json.JSONArray? {
        val prefer = (if (ignoreDuplicates) "resolution=ignore-duplicates," else "") + "return=representation"
        val b = Request.Builder().url("$URL/rest/v1/$path").post(body.toString().toRequestBody(JSON))
            .header("Prefer", prefer)
        val t = exec(b, true).trim()
        if (t.isEmpty()) return org.json.JSONArray()
        return if (t.startsWith("[")) org.json.JSONArray(t) else org.json.JSONArray().put(org.json.JSONObject(t))
    }

    suspend fun post(path: String, body: Any, upsert: Boolean = false) {
        val b = Request.Builder().url("$URL/rest/v1/$path").post(body.toString().toRequestBody(JSON))
            .header("Prefer", if (upsert) "resolution=merge-duplicates,return=minimal" else "return=minimal")
        exec(b, true)
    }

    suspend fun patch(path: String, body: Any) {
        exec(Request.Builder().url("$URL/rest/v1/$path").patch(body.toString().toRequestBody(JSON)).header("Prefer", "return=minimal"), true)
    }

    suspend fun delete(path: String) { exec(Request.Builder().url("$URL/rest/v1/$path").delete(), true) }

    private fun parse(s: String): Any? {
        val t = s.trim(); if (t.isEmpty() || t == "null") return null
        if (t == "true") return true
        if (t == "false") return false
        return if (t.startsWith("[")) JSONArray(t) else if (t.startsWith("{")) JSONObject(t) else t.toLongOrNull() ?: t.toDoubleOrNull()
    }
}

data class Track(val id: String, val title: String, val artist: String, val cover: String?, val dur: Int, val artistId: String?, val album: String?)
data class ArtistItem(val id: String, val name: String, val thumb: String?)
data class AlbumItem(val title: String, val artist: String, val cover: String?, val tracks: List<Track>)
data class Section(val id: String, val type: String, val title: String, val subtitle: String?, val cover: String?,
                   val tracks: List<Track>, val albums: List<AlbumItem>, val artists: List<ArtistItem>)

private fun JSONObject.str(k: String): String? = if (isNull(k)) null else optString(k).takeIf { it.isNotBlank() }

fun JSONObject.toTrack() = Track(optString("yt_video_id"), optString("title"), optString("artist"), str("cover_url") ?: str("thumbnail_url"), optInt("duration_s"), str("artist_id"), str("album"))
fun JSONArray?.tracks(): List<Track> = if (this == null) emptyList() else (0 until length()).mapNotNull { i ->
    optJSONObject(i)?.let { row -> row.toTrack().takeIf { it.id.isNotBlank() && it.title.isNotBlank() }?.also { t ->
        val lang = row.optString("sublang").ifBlank { row.optString("language").ifBlank { row.optString("lang") } }
        if (lang.isNotBlank() && lang != "null" && lang != "south") LangGuard.rememberChart(lang, listOf(t))
    } }
}
fun JSONArray?.artistItems(): List<ArtistItem> = if (this == null) emptyList() else (0 until length()).mapNotNull { i ->
    optJSONObject(i)?.let { ArtistItem(it.optString("id"), it.optString("name"), it.str("thumbnail_url")) } }

data class Feed(val sections: List<Section>, val favouritesId: Long?)

/** Daily Mix ("made_for_you"): drop songs by lesser-known artists the user does not already play. Uses only cached fame, and warms the cache in the background for next time. */
private fun gateMade(type: String, l: List<Track>): List<Track> {
    if (type != "made_for_you" || l.isEmpty()) return l
    val ids = l.map { it.artistId }
    kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch { try { Fame.warm(ids) } catch (e: Exception) { } }
    val kept = l.filter { t -> TasteProfile.affinity(t.artist) > 0.5 || Fame.score(listOf(t.artistId)).let { f -> f <= 0f || f >= 0.5f } }
    val pool = if (kept.size >= 5) kept else l
    // Order by what he really plays: on-device affinity (plays, likes, skips, recency) pulls his artists up,
    // the server's round-robin position keeps the mix varied. Songs he has no history with keep their server order.
    val ordered = pool.withIndex().sortedByDescending { (i, t) -> minOf(TasteProfile.affinity(t.artist), 6.0) / 6.0 * 0.6 - i.toDouble() / pool.size * 0.4 }.map { it.value }
    return varied(ordered, 3)
}

/** Variety pass for generated mixes: drop exact repeats, keep at most [cap] songs per artist, and never put the same artist twice in a row when another choice exists. */
fun varied(l: List<Track>, cap: Int): List<Track> {
    val seenIds = HashSet<String>(); val perArtist = HashMap<String, Int>()
    val kept = l.filter { t -> val k = TasteProfile.key(t.artist); seenIds.add(t.id) && (perArtist.merge(k, 1, Int::plus) ?: 1) <= cap }
    if (kept.size < 5) return l
    val rest = ArrayList(kept); val out = ArrayList<Track>(kept.size)
    while (rest.isNotEmpty()) {
        val last = out.lastOrNull()?.let { TasteProfile.key(it.artist) }
        val i = rest.indexOfFirst { TasteProfile.key(it.artist) != last }.let { if (it < 0) 0 else it }
        out.add(rest.removeAt(i))
    }
    return out
}

fun parseFeed(j: JSONObject): Feed {
    val arr = j.optJSONArray("sections") ?: JSONArray()
    val secs = (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }.map { s ->
        val albs = s.optJSONArray("albums")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map { o ->
            AlbumItem(o.optString("album"), o.optString("artist"), o.str("cover_url"), o.optJSONArray("tracks").tracks()) } } ?: emptyList()
        Section(s.optString("id"), s.optString("type"), s.optString("title"), s.str("subtitle"), s.str("cover_url"),
            gateMade(s.optString("type"), LangGuard.filter(s.optJSONArray("tracks").tracks())), albs.map { al -> al.copy(tracks = LangGuard.filter(al.tracks)) }.filter { it.tracks.isNotEmpty() }, s.optJSONArray("artists").artistItems())
    }
    return Feed(secs, if (j.isNull("favourites_playlist_id")) null else j.optLong("favourites_playlist_id"))
}

/** Server-side flag (once per account). A failed network call must never throw the user back to the picker. */
suspend fun onboardingDone(): Boolean {
    val flag = "onb_" + (Api.uid ?: "")
    if (S.b(flag)) return true
    val r = Api.rpc("onboarding_done")
    val done = r == true || r?.toString() == "true"
    if (done) S.put(flag, true)
    return done
}

fun humanErr(e: Exception): String {
    val m = (e.message ?: "").lowercase()
    return when {
        e !is ApiError && (e is java.io.IOException) -> "No connection. Check your internet and try again."
        "row-level security" in m || "not allowed" in m -> "This account is not allowed yet. Ask Ayush to add your email."
        "locked by host" in m -> "The host has locked this."
        "listen-only" in m -> "You are listen-only in this room."
        "muted" in m -> "The host muted you."
        "at least 3" in m -> "Pick at least 3 artists."
        "network" in m || "unable to resolve" in m || "timeout" in m || "timed out" in m || "failed to connect" in m -> "No connection. Check your internet and try again."
        "invalid login" in m || "invalid_credentials" in m -> "Wrong email or password."
        "already registered" in m || "already been registered" in m -> "This email already has an account. Sign in instead."
        else -> "Something went wrong. Please try again."
    }
}
