package br.escudo.privado.golpe

import android.content.Context
import br.escudo.privado.data.EventLog
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * PIN do app + SENHA DE COAÇÃO.
 * Se alguém te obrigar a abrir o app, digite o PIN de coação: o app abre normalmente,
 * mas em silêncio aciona o pânico (corta a internet / trava a tela) e registra o evento.
 */
object Duress {
    enum class Result { OK, DURESS, WRONG, NOT_SET }

    private const val ITER = 120_000

    fun hash(pin: String, salt: ByteArray): String {
        val k = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(PBEKeySpec(pin.toCharArray(), salt, ITER, 256)).encoded
        return k.joinToString("") { "%02x".format(it) }
    }

    private fun salt(gs: GolpeSettings): ByteArray {
        gs.str("pin_salt")?.let { s -> return s.chunked(2).map { it.toInt(16).toByte() }.toByteArray() }
        val b = ByteArray(16).also(SecureRandom()::nextBytes)
        gs.putStr("pin_salt", b.joinToString("") { "%02x".format(it) })
        return b
    }

    fun validPin(p: String) = p.length in 4..12 && p.all(Char::isDigit)

    fun hasPin(c: Context) = GolpeSettings(c).str("pin_hash") != null
    fun hasDuress(c: Context) = GolpeSettings(c).str("duress_hash") != null

    fun setPin(c: Context, pin: String?) {
        val gs = GolpeSettings(c)
        if (pin == null) { gs.putStr("pin_hash", null); gs.putStr("duress_hash", null); return }
        require(validPin(pin))
        gs.putStr("pin_hash", hash(pin, salt(gs)))
    }

    fun setDuress(c: Context, pin: String?) {
        val gs = GolpeSettings(c)
        if (pin == null) { gs.putStr("duress_hash", null); return }
        require(validPin(pin))
        val h = hash(pin, salt(gs))
        require(h != gs.str("pin_hash")) { "O PIN de coação precisa ser diferente do PIN normal" }
        gs.putStr("duress_hash", h)
    }

    private fun eq(a: String?, b: String) = a != null && MessageDigest.isEqual(a.toByteArray(), b.toByteArray())

    /** Verifica o PIN digitado. Em coação, já dispara o pânico silencioso. */
    fun check(c: Context, pin: String): Result {
        val gs = GolpeSettings(c)
        val ph = gs.str("pin_hash") ?: return Result.NOT_SET
        val h = hash(pin, salt(gs))
        return when {
            eq(ph, h) -> Result.OK
            eq(gs.str("duress_hash"), h) -> { trigger(c); Result.DURESS }
            else -> Result.WRONG
        }
    }

    fun trigger(c: Context) {
        EventLog.add(c, EventLog.LOCK, "SENHA DE COAÇÃO usada: pânico silencioso acionado")
        val gs = GolpeSettings(c)
        Thread {
            try { if (gs.duressLocks) GolpeHooks.silentPanic(c) } catch (_: Exception) {}
        }.start()
    }
}
