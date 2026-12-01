package br.escudo.privado.vpn

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/** Quem tentou enviar telemetria: contagem de bloqueios por app e por domínio. */
object TelemetryStats {
    private const val FILE = "telemetria.json"
    private val data = ConcurrentHashMap<String, ConcurrentHashMap<String, AtomicLong>>()
    private val dirty = AtomicLong()
    @Volatile private var loaded = false

    @Synchronized
    private fun ensure(ctx: Context) {
        if (loaded) return
        loaded = true
        try {
            val f = File(ctx.filesDir, FILE)
            if (!f.exists()) return
            val j = JSONObject(f.readText())
            j.keys().forEach { app ->
                val d = j.getJSONObject(app)
                val m = ConcurrentHashMap<String, AtomicLong>()
                d.keys().forEach { m[it] = AtomicLong(d.getLong(it)) }
                data[app] = m
            }
        } catch (_: Exception) {
        }
    }

    fun record(ctx: Context, app: String, domain: String) {
        ensure(ctx)
        data.getOrPut(app) { ConcurrentHashMap() }.getOrPut(domain) { AtomicLong() }.incrementAndGet()
        if (dirty.incrementAndGet() % 25 == 0L) save(ctx)
    }

    @Synchronized
    fun save(ctx: Context) {
        val j = JSONObject()
        data.forEach { (app, m) ->
            val d = JSONObject()
            m.forEach { (dom, n) -> d.put(dom, n.get()) }
            j.put(app, d)
        }
        File(ctx.filesDir, FILE).writeText(j.toString())
    }

    data class AppStat(val app: String, val total: Long, val domains: List<Pair<String, Long>>)

    fun snapshot(ctx: Context): List<AppStat> {
        ensure(ctx)
        return data.map { (app, m) ->
            val doms = m.map { it.key to it.value.get() }.sortedByDescending { it.second }
            AppStat(app, doms.sumOf { it.second }, doms)
        }.sortedByDescending { it.total }
    }

    @Synchronized
    fun reset(ctx: Context) {
        data.clear()
        File(ctx.filesDir, FILE).delete()
    }
}
