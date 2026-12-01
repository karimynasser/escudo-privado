package br.escudo.privado.security

import br.escudo.privado.data.Net
import java.security.MessageDigest

/**
 * Verifica se uma senha já apareceu em vazamentos (Have I Been Pwned, "k-anonymity"):
 * só os 5 primeiros caracteres do hash SHA-1 saem do aparelho — nunca a senha.
 */
object Pwned {
    fun sha1(s: String): String =
        MessageDigest.getInstance("SHA-1").digest(s.toByteArray(Charsets.UTF_8)).joinToString("") { "%02X".format(it) }

    /** Procura o sufixo na resposta da API ("SUFIXO:contagem" por linha). */
    fun countInResponse(response: String, suffix: String): Int =
        response.lineSequence().map { it.trim() }.firstOrNull { it.substringBefore(':').equals(suffix, true) }
            ?.substringAfter(':')?.trim()?.toIntOrNull() ?: 0

    /** Quantas vezes a senha aparece em vazamentos (0 = não encontrada). Rodar fora da thread principal. */
    fun check(password: String): Int {
        val h = sha1(password)
        val resp = Net.get("https://api.pwnedpasswords.com/range/${h.take(5)}", 15_000)
        return countInResponse(resp, h.drop(5))
    }
}
