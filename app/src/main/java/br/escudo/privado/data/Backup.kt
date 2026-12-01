package br.escudo.privado.data

import android.content.Context
import android.net.Uri
import org.json.JSONObject
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Backup das configurações num arquivo protegido por SENHA (PBKDF2-SHA256 + AES-256-GCM).
 * Serve para trocar de celular: listas, firewall, limites de tempo, modo foco, redes confiáveis...
 * Não leva dados que só valem neste aparelho (autorizações, histórico, IP de referência).
 */
object Backup {
    const val FORMAT = "escudo-backup"
    private const val ITERATIONS = 310_000

    /** Chaves que NÃO entram no backup (dependem do aparelho ou são estado interno). */
    private val EXCLUDED = setOf(
        "vpn_consented", "onboarded", "baseline_ip", "last_scan", "perm_snapshot",
        "lists_updated", "last_weekly", "shield_mode", "monitor",
        "g_travel", "g_last_monthly", "g_sys_snapshot", "g_trackers", "g_travel_prev_notif"
    )
    private val EXCLUDED_PREFIX = listOf("flag_", "l_", "s_", "g_l_")

    fun include(key: String) = key !in EXCLUDED && EXCLUDED_PREFIX.none { key.startsWith(it) }

    fun filter(all: JSONObject): JSONObject {
        val out = JSONObject()
        all.keys().forEach { k -> if (include(k)) out.put(k, all.get(k)) }
        return out
    }

    private fun key(password: CharArray, salt: ByteArray): SecretKeySpec {
        val f = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val k = f.generateSecret(PBEKeySpec(password, salt, ITERATIONS, 256)).encoded
        return SecretKeySpec(k, "AES")
    }

    private fun b64(b: ByteArray) = Base64.getEncoder().encodeToString(b)
    private fun unb64(s: String) = Base64.getDecoder().decode(s)

    fun encrypt(plain: String, password: CharArray): String {
        val rnd = SecureRandom()
        val salt = ByteArray(16).also(rnd::nextBytes)
        val iv = ByteArray(12).also(rnd::nextBytes)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key(password, salt), GCMParameterSpec(128, iv))
        c.updateAAD(FORMAT.toByteArray())
        val ct = c.doFinal(plain.toByteArray(Charsets.UTF_8))
        return JSONObject()
            .put("format", FORMAT).put("v", 1).put("kdf", "PBKDF2-SHA256").put("iter", ITERATIONS)
            .put("salt", b64(salt)).put("iv", b64(iv)).put("data", b64(ct))
            .toString(2)
    }

    /** Lança exceção com mensagem amigável se a senha estiver errada ou o arquivo for inválido. */
    fun decrypt(file: String, password: CharArray): String {
        val j = try { JSONObject(file) } catch (_: Exception) { throw IllegalArgumentException("Arquivo não é um backup do Escudo") }
        if (j.optString("format") != FORMAT) throw IllegalArgumentException("Arquivo não é um backup do Escudo")
        val iter = j.optInt("iter", ITERATIONS)
        if (iter < 100_000 || iter > 5_000_000) throw IllegalArgumentException("Backup com parâmetros inválidos")
        val salt = unb64(j.getString("salt"))
        val f = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val k = SecretKeySpec(f.generateSecret(PBEKeySpec(password, salt, iter, 256)).encoded, "AES")
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, k, GCMParameterSpec(128, unb64(j.getString("iv"))))
        c.updateAAD(FORMAT.toByteArray())
        return try { String(c.doFinal(unb64(j.getString("data"))), Charsets.UTF_8) }
        catch (_: Exception) { throw IllegalArgumentException("Senha incorreta ou arquivo corrompido") }
    }

    fun export(ctx: Context, uri: Uri, password: CharArray): Int {
        val data = filter(SecureStore.snapshot(ctx))
        val payload = JSONObject().put("app", ctx.packageName).put("created", System.currentTimeMillis()).put("settings", data)
        ctx.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(encrypt(payload.toString(), password).toByteArray()) }
        EventLog.add(ctx, EventLog.AV, "Backup das configurações exportado (${data.length()} itens)")
        return data.length()
    }

    fun import(ctx: Context, uri: Uri, password: CharArray): Int {
        val text = ctx.contentResolver.openInputStream(uri)!!.use { s ->
            val b = s.readBytes(); if (b.size > 5_000_000) throw IllegalArgumentException("Arquivo grande demais"); String(b)
        }
        val payload = JSONObject(decrypt(text, password))
        val settings = filter(payload.getJSONObject("settings"))
        SecureStore.merge(ctx, settings)
        EventLog.add(ctx, EventLog.AV, "Backup das configurações restaurado (${settings.length()} itens)")
        return settings.length()
    }
}
