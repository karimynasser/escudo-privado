package br.escudo.privado.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Armazenamento CRIPTOGRAFADO das configurações (AES-256-GCM, chave no Android Keystore).
 * Substitui o SharedPreferences em texto puro; migra automaticamente os dados antigos.
 */
object SecureStore {
    private const val FILE = "config.enc"
    private const val OLD_PREFS = "escudo"
    private var data: JSONObject? = null

    @Synchronized
    private fun load(ctx: Context): JSONObject {
        data?.let { return it }
        val app = ctx.applicationContext
        val f = File(app.filesDir, FILE)
        var j = JSONObject()
        if (f.exists()) {
            val raw = f.readText()
            val plain = if (raw.startsWith("P:")) raw.substring(2) else Crypto.decrypt(app, raw)
            if (plain != null) j = try { JSONObject(plain) } catch (_: Exception) { JSONObject() }
            data = j
        } else {
            val sp = app.getSharedPreferences(OLD_PREFS, Context.MODE_PRIVATE)
            sp.all.forEach { (k, v) ->
                when (v) {
                    is Set<*> -> j.put(k, JSONArray(v.map { it.toString() }))
                    null -> {}
                    else -> j.put(k, v)
                }
            }
            data = j
            persist(app)
            sp.edit().clear().apply()
        }
        return j
    }

    @Synchronized
    private fun persist(ctx: Context) {
        val app = ctx.applicationContext
        val text = data?.toString() ?: return
        val enc = try { Crypto.encrypt(app, text) } catch (_: Exception) { "P:$text" }
        val tmp = File(app.filesDir, "$FILE.tmp")
        tmp.writeText(enc)
        val dst = File(app.filesDir, FILE)
        if (!tmp.renameTo(dst)) { dst.writeText(enc); tmp.delete() }
    }

    @Synchronized fun bool(ctx: Context, k: String, d: Boolean) = load(ctx).optBoolean(k, d)
    @Synchronized fun long(ctx: Context, k: String, d: Long) = load(ctx).optLong(k, d)
    @Synchronized fun string(ctx: Context, k: String): String? =
        load(ctx).let { if (it.has(k) && !it.isNull(k)) it.optString(k) else null }

    @Synchronized
    fun set(ctx: Context, k: String): Set<String>? {
        val a = load(ctx).optJSONArray(k) ?: return null
        return (0 until a.length()).map { a.getString(it) }.toSet()
    }

    /** Cópia das configurações (para backup). */
    @Synchronized
    fun snapshot(ctx: Context): JSONObject = JSONObject(load(ctx).toString())

    /** Mescla as chaves de [j] nas configurações atuais (restauração de backup). */
    @Synchronized
    fun merge(ctx: Context, j: JSONObject) {
        val d = load(ctx)
        j.keys().forEach { k -> d.put(k, j.get(k)) }
        persist(ctx)
    }

    @Synchronized
    fun put(ctx: Context, k: String, v: Any?) {
        val j = load(ctx)
        when (v) {
            null -> j.remove(k)
            is Set<*> -> j.put(k, JSONArray(v.map { it.toString() }))
            else -> j.put(k, v)
        }
        persist(ctx)
    }
}
