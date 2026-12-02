// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.metrolist.music.wavy

import android.os.Handler
import android.os.Looper
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Free Supabase Realtime (broadcast only, no database stream). When a phone changes the room (play, pause, skip, add, chat)
 * it sends a tiny "poke" after the server call finished; every other phone in the room then reads the room state at once
 * instead of waiting for its next 0.9 s poll. The normal polling keeps running as the fallback, so a dropped socket costs nothing.
 */
object PartyRealtime {
    private val client = OkHttpClient.Builder().pingInterval(0, TimeUnit.SECONDS).readTimeout(0, TimeUnit.SECONDS).build()
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var ws: WebSocket? = null
    @Volatile private var topic = ""
    @Volatile private var active = false
    @Volatile var connected = false
    private var onPoke: (() -> Unit)? = null
    /** The server now pushes the new playback numbers inside the poke itself, so a phone can act at once and confirm with a normal read right after. */
    private var onFast: ((JSONObject) -> Unit)? = null
    @Volatile var onTyping: ((String) -> Unit)? = null
    private var ref = 1
    private var beat: Thread? = null
    @Volatile private var fails = 0
    /** Reconnect with exponential backoff and jitter (1 s, 2, 4, 8, 16, 30 s cap): a flapping link used to be hammered every 3 s flat. */
    private fun retry(webSocket: WebSocket) {
        connected = false
        val n = fails.coerceAtMost(5); fails++
        val base = (1000L shl n).coerceAtMost(30000L)
        val wait = base + (Math.random() * base * 0.3).toLong()
        val wait0 = wait
        main.post { PartyLog.add("realtime reconnecting in ${wait0 / 1000} s") }
        main.postDelayed({ if (active && ws === webSocket) open() }, wait)
    }
    @Synchronized private fun setBeat(t: Thread?) { beat?.interrupt(); beat = t }

    @Synchronized private fun nextRef(): String = (++ref).toString()

    /** Stops only if this owner still holds the connection: the old room screen is disposed after the new one has started, and must not close the new one's socket. */
    fun stopFor(poke: () -> Unit) { if (onPoke === poke) stop() }

    fun start(pid: String, poke: () -> Unit, fast: ((JSONObject) -> Unit)? = null) {
        stop(); active = true; onPoke = poke; onFast = fast; topic = "realtime:party-$pid"; open()
        val th = Thread { try { while (active) { Thread.sleep(25000); ws?.send("{\"topic\":\"phoenix\",\"event\":\"heartbeat\",\"payload\":{},\"ref\":\"" + nextRef() + "\"}") } } catch (_: Exception) { } }; th.isDaemon = true; setBeat(th); th.start()
    }

    private fun open() {
        if (!active) return
        val req = Request.Builder().url(Api.URL.replace("https://", "wss://") + "/realtime/v1/websocket?apikey=" + Api.KEY + "&vsn=1.0.0").build()
        ws = client.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (!active || ws !== webSocket) { webSocket.close(1000, null); return }
                val join = JSONObject().put("topic", topic).put("event", "phx_join").put("ref", "1").put("join_ref", "1")
                    .put("payload", JSONObject().put("config", JSONObject().put("broadcast", JSONObject().put("self", false).put("ack", false)).put("presence", JSONObject().put("key", "")).put("private", false)))
                webSocket.send(join.toString())
            }
            override fun onMessage(webSocket: WebSocket, text: String) {
                if (!active || ws !== webSocket) return
                try {
                    val o = JSONObject(text); val ev = o.optString("event")
                    if (ev == "phx_reply" && o.optString("topic") == topic) { connected = o.optJSONObject("payload")?.optString("status") == "ok"; if (connected) fails = 0 }
                    if (ev == "broadcast" && o.optJSONObject("payload")?.optString("event") == "poke") { val pl = o.optJSONObject("payload")?.optJSONObject("payload"); main.post { if (active && ws === webSocket) { PartyLog.add("realtime update received"); if (pl != null && pl.has("v") && pl.has("st")) { try { onFast?.invoke(pl) } catch (_: Exception) { } }; onPoke?.invoke() } } }
                    if (ev == "broadcast" && o.optJSONObject("payload")?.optString("event") == "typing") { val n = o.optJSONObject("payload")?.optJSONObject("payload")?.optString("name") ?: ""; if (n.isNotBlank()) main.post { onTyping?.invoke(n.take(30)) } }
                } catch (_: Exception) { }
            }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) { if (ws !== webSocket) return; if (active) retry(webSocket) }
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) { if (ws !== webSocket) return; if (active) retry(webSocket) }
        })
    }

    /** Tell the other phones that something changed. When the server answered with the fresh playback numbers they
     *  ride inside the poke, so the other phones apply the change at once and the next read just confirms it. Silent if the socket is down. */
    fun poke(payload: JSONObject? = null) {
        try {
            val m = JSONObject().put("topic", topic).put("event", "broadcast").put("ref", nextRef())
                .put("payload", JSONObject().put("type", "broadcast").put("event", "poke").put("payload", payload ?: JSONObject()))
            ws?.send(m.toString())
        } catch (_: Exception) { }
    }

    /** Tell the other phones this person is typing. Silent if the socket is down. */
    fun typing(name: String) {
        try {
            val m = JSONObject().put("topic", topic).put("event", "broadcast").put("ref", nextRef())
                .put("payload", JSONObject().put("type", "broadcast").put("event", "typing").put("payload", JSONObject().put("name", name)))
            ws?.send(m.toString())
        } catch (_: Exception) { }
    }

    fun stop() { active = false; connected = false; onTyping = null; try { ws?.close(1000, null) } catch (_: Exception) { }; ws = null; setBeat(null) }
}
