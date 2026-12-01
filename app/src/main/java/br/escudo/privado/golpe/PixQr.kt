package br.escudo.privado.golpe

/**
 * Lê o "Pix Copia e Cola" / QR code do Pix (padrão EMV BR Code do Banco Central) e mostra
 * PARA QUEM o dinheiro vai antes de você pagar. Detecta código adulterado (CRC inválido).
 */
object PixQr {

    data class Pix(
        val valid: Boolean,
        val crcOk: Boolean,
        val key: String?,
        val dynamicUrl: String?,
        val name: String?,
        val city: String?,
        val amount: String?,
        val txid: String?,
        val info: String?,
    ) {
        val keyType: String? get() = key?.let { keyTypeOf(it) }
    }

    /** TLV do EMV: id(2) + tamanho(2) + valor. */
    fun parseTlv(s: String): Map<String, String>? {
        val out = LinkedHashMap<String, String>()
        var i = 0
        while (i < s.length) {
            if (i + 4 > s.length) return null
            val id = s.substring(i, i + 2)
            val len = s.substring(i + 2, i + 4).toIntOrNull() ?: return null
            if (i + 4 + len > s.length) return null
            out[id] = s.substring(i + 4, i + 4 + len)
            i += 4 + len
        }
        return out
    }

    /** CRC16-CCITT (poly 0x1021, init 0xFFFF), usado no campo 63. */
    fun crc16(data: String): String {
        var crc = 0xFFFF
        for (b in data.toByteArray(Charsets.UTF_8)) {
            crc = crc xor ((b.toInt() and 0xFF) shl 8)
            repeat(8) { crc = if (crc and 0x8000 != 0) (crc shl 1) xor 0x1021 else crc shl 1 }
            crc = crc and 0xFFFF
        }
        return "%04X".format(crc)
    }

    fun looksLikePix(s: String) = s.trim().startsWith("000201") && s.contains("br.gov.bcb.pix", ignoreCase = true)

    fun parse(raw: String): Pix? {
        val s = raw.trim()
        if (!looksLikePix(s)) return null
        val top = parseTlv(s) ?: return Pix(false, false, null, null, null, null, null, null, null)
        val crcIdx = s.lastIndexOf("6304")
        val crcOk = crcIdx >= 0 && crcIdx + 8 == s.length && crc16(s.substring(0, crcIdx + 4)).equals(s.substring(crcIdx + 4), true)
        var key: String? = null; var url: String? = null; var info: String? = null
        // Conta do recebedor: campos 26 a 51, o que tiver o GUI do Pix
        (26..51).map { "%02d".format(it) }.forEach { id ->
            val sub = top[id]?.let(::parseTlv) ?: return@forEach
            if (sub["00"]?.equals("br.gov.bcb.pix", true) == true) {
                key = sub["01"]; info = sub["02"]; url = sub["25"]
            }
        }
        val add = top["62"]?.let(::parseTlv)
        return Pix(true, crcOk, key, url, top["59"], top["60"], top["54"], add?.get("05"), info)
    }

    /** Tipo da chave Pix (pura). */
    fun keyTypeOf(k: String): String = when {
        Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$").matches(k) -> "Chave aleatória"
        k.contains('@') -> "E-mail"
        Regex("^\\+55\\d{10,11}$").matches(k) -> "Celular"
        Regex("^\\d{11}$").matches(k) -> "CPF"
        Regex("^\\d{14}$").matches(k) -> "CNPJ"
        else -> "Outro"
    }

    /** Avisos sobre o Pix (pura). */
    fun warnings(p: Pix): List<String> = buildList {
        if (!p.valid) add("Código Pix malformado.")
        if (p.valid && !p.crcOk) add("O código foi ALTERADO (verificação CRC falhou). Não pague.")
        if (p.name.isNullOrBlank()) add("Sem nome do recebedor.")
        if (p.dynamicUrl != null && !p.dynamicUrl.contains("pix", true) && !p.dynamicUrl.contains("bcb", true))
            add("Pix dinâmico com endereço incomum: ${p.dynamicUrl}")
        if (p.keyType == "CPF" || p.keyType == "Celular")
            add("O dinheiro vai para uma PESSOA FÍSICA. Se era para pagar uma empresa, boleto ou loja, desconfie.")
        if (p.amount == null) add("Sem valor definido: você digita o valor (confira duas vezes).")
    }
}
