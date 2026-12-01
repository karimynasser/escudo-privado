package br.escudo.privado.golpe

import java.security.SecureRandom
import kotlin.math.log2

/** Gerador e medidor de força de senhas — tudo local. A checagem de vazamento usa k-anonimato (Pwned). */
object Passwords {
    private const val LOWER = "abcdefghijkmnopqrstuvwxyz"
    private const val UPPER = "ABCDEFGHJKLMNPQRSTUVWXYZ"
    private const val DIGITS = "23456789"
    private const val SYMBOLS = "!@#$%&*?-_=+"

    private val WORDS = ("abacate abelha abrigo acerola agulha alface algodao alicate ameixa amora anzol apito areia armario arroz " +
        "asfalto atum aveia azeite balde banana barco batata bigode biscoito bolacha boneca borracha bussola cabide cacau caderno " +
        "cafe caju caneca canela caneta capivara carambola caramelo carroca castanha cebola cenoura cereja chave chinelo chuva " +
        "cidreira cinema coelho colher cometa copo coruja cristal cupim dado degrau diamante domino escada espelho estrela " +
        "farofa feijao ferrugem figo flauta floresta formiga fuba gaivota garfo gaveta girafa goiaba gravata guarana horta " +
        "iogurte jabuti jaca jacare janela jardim jiboia lagarto lanterna laranja lapis leque limao lontra macaco mamao mandioca " +
        "manga maracuja martelo melancia mochila moeda morango navio neblina nuvem oceano orquidea ovelha palito panela papagaio " +
        "pastel peteca pimenta pinguim pipoca pitanga planeta polvo pomar quiabo rabanete radio relogio repolho sabonete sapato " +
        "sereia tamanco tapioca tatu teclado telhado tesoura tijolo tomate trator tucano uva vassoura veleiro violao xicara zebra")
        .split(' ').filter(String::isNotBlank).distinct()

    fun generate(length: Int = 16, symbols: Boolean = true, rnd: SecureRandom = SecureRandom()): String {
        val sets = listOfNotNull(LOWER, UPPER, DIGITS, if (symbols) SYMBOLS else null)
        val all = sets.joinToString("")
        val chars = sets.map { it[rnd.nextInt(it.length)] }.toMutableList() // ao menos 1 de cada tipo
        while (chars.size < length) chars += all[rnd.nextInt(all.length)]
        for (i in chars.indices.reversed()) { val j = rnd.nextInt(i + 1); val t = chars[i]; chars[i] = chars[j]; chars[j] = t }
        return chars.joinToString("")
    }

    /** Frase-senha fácil de lembrar: palavras + número. */
    fun passphrase(words: Int = 5, rnd: SecureRandom = SecureRandom()): String =
        (1..words).joinToString("-") { WORDS[rnd.nextInt(WORDS.size)] } + "-" + (10 + rnd.nextInt(90))

    private val COMMON = setOf("123456", "12345678", "123456789", "senha", "senha123", "password", "qwerty", "abc123",
        "111111", "000000", "123123", "brasil", "flamengo", "corinthians", "palmeiras", "102030", "iloveyou", "admin")

    data class Strength(val score: Int, val label: String, val bits: Int, val tips: List<String>)

    fun strength(p: String): Strength {
        if (p.isEmpty()) return Strength(0, "Vazia", 0, emptyList())
        var pool = 0
        if (p.any(Char::isLowerCase)) pool += 26
        if (p.any(Char::isUpperCase)) pool += 26
        if (p.any(Char::isDigit)) pool += 10
        if (p.any { !it.isLetterOrDigit() }) pool += 20
        var bits = (p.length * log2(pool.coerceAtLeast(2).toDouble())).toInt()
        val tips = mutableListOf<String>()
        val low = p.lowercase()
        if (low in COMMON || COMMON.any { low.startsWith(it) && p.length <= it.length + 2 }) { bits = minOf(bits, 10); tips += "Senha muito comum." }
        if (Regex("(.)\\1{2,}").containsMatchIn(p)) { bits -= 10; tips += "Evite repetir o mesmo caractere." }
        if (Regex("(0123|1234|2345|3456|4567|5678|6789|abcd|qwer)").containsMatchIn(low)) { bits -= 10; tips += "Evite sequências (1234, abcd)." }
        if (Regex("(19|20)\\d{2}").containsMatchIn(p)) tips += "Anos (de nascimento?) são fáceis de adivinhar."
        if (p.length < 12) tips += "Use 12 caracteres ou mais."
        bits = bits.coerceAtLeast(0)
        val score = when { bits < 28 -> 0; bits < 40 -> 1; bits < 60 -> 2; bits < 80 -> 3; else -> 4 }
        val label = listOf("Muito fraca", "Fraca", "Razoável", "Forte", "Muito forte")[score]
        return Strength(score, label, bits, tips)
    }
}
