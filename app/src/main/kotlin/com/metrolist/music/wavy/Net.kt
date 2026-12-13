// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.metrolist.music.wavy

/**
 * One place that decides who answers a call, so no feature depends on a single provider.
 *
 * A feature lists its providers in the order they should be tried. Each attempt gets its own short timeout, a
 * failed provider is retried once with a small pause, and a provider that keeps failing is skipped for a few
 * minutes so the next call does not wait on it again. The user only ever sees the final result: the app recovers
 * quietly, and the log says which provider actually served the call.
 */
object Net {
    private const val COOLDOWN_MS = 3 * 60_000L
    private const val FAILS_BEFORE_COOLDOWN = 2

    private val fails = HashMap<String, Int>()
    private val coolUntil = HashMap<String, Long>()

    fun cooling(name: String): Boolean = (coolUntil[name] ?: 0L) > System.currentTimeMillis()

    private fun note(name: String, ok: Boolean) {
        synchronized(fails) {
            if (ok) {
                fails.remove(name); coolUntil.remove(name)
            } else {
                val n = (fails[name] ?: 0) + 1
                fails[name] = n
                if (n >= FAILS_BEFORE_COOLDOWN) {
                    coolUntil[name] = System.currentTimeMillis() + COOLDOWN_MS
                    fails[name] = 0
                    android.util.Log.i("WavyNet", name + " cooling down for 3 min after " + n + " failures")
                }
            }
        }
    }

    class Provider<T>(val name: String, val timeoutMs: Long = 9_000, val call: suspend () -> T?)

    /** Tries each provider in order and returns the first real answer, or null when every one of them fails. */
    suspend fun <T> chain(feature: String, providers: List<Provider<T>>): T? {
        // a cooldown exists to stop a broken provider from holding up a working one. With a single provider there is
        // nothing to fall back to, so sitting it out only means telling the listener "no" without even asking.
        val single = providers.size == 1
        for (p in providers) {
            if (!single && cooling(p.name)) {
                android.util.Log.i("WavyNet", feature + ": skip " + p.name + " (cooling down)")
                continue
            }
            // one attempt per provider: the backend already retries the provider itself, and a second round
            // here only made the listener wait twice as long for the same answer
            val rounds = if (single) 1 else 2
            for (attempt in 1..rounds) {
                val t0 = System.currentTimeMillis()
                val r = try {
                    kotlinx.coroutines.withTimeout(p.timeoutMs) { p.call() }
                } catch (e: kotlinx.coroutines.CancellationException) { throw e
                } catch (e: Throwable) { null }
                val ms = System.currentTimeMillis() - t0
                if (r != null) {
                    note(p.name, true)
                    android.util.Log.i("WavyNet", feature + ": served by " + p.name + " in " + ms + "ms (attempt " + attempt + ")")
                    return r
                }
                note(p.name, false)
                android.util.Log.i("WavyNet", feature + ": " + p.name + " failed in " + ms + "ms (attempt " + attempt + ")")
                if (attempt == 1) kotlinx.coroutines.delay(350)
            }
        }
        android.util.Log.i("WavyNet", feature + ": no provider could answer")
        return null
    }
}
