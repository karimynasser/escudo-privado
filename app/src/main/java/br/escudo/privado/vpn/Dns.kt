package br.escudo.privado.vpn

/** Leitura/escrita mínima de pacotes IPv4 + UDP + DNS para o filtro local. */
object Dns {
    class Query(
        val srcIp: ByteArray,
        val dstIp: ByteArray,
        val srcPort: Int,
        val payload: ByteArray,
        val domain: String,
    )

    private fun u16(b: ByteArray, off: Int): Int =
        ((b[off].toInt() and 0xFF) shl 8) or (b[off + 1].toInt() and 0xFF)

    /** Retorna a consulta DNS contida no pacote, ou null se não for DNS sobre IPv4/UDP. */
    fun parseQuery(p: ByteArray, len: Int): Query? {
        if (len < 28) return null
        if ((p[0].toInt() shr 4) and 0xF != 4) return null
        val ihl = (p[0].toInt() and 0xF) * 4
        if (p[9].toInt() != 17) return null // UDP
        val total = minOf(u16(p, 2), len)
        if (ihl + 8 > total) return null
        val srcPort = u16(p, ihl)
        val dstPort = u16(p, ihl + 2)
        if (dstPort != 53) return null
        val udpLen = u16(p, ihl + 4)
        val start = ihl + 8
        val end = minOf(ihl + udpLen, total)
        if (end - start < 12) return null
        val dns = p.copyOfRange(start, end)
        val domain = qname(dns) ?: return null
        return Query(p.copyOfRange(12, 16), p.copyOfRange(16, 20), srcPort, dns, domain)
    }

    fun qname(d: ByteArray): String? {
        var i = 12
        val sb = StringBuilder()
        while (i < d.size) {
            val len = d[i].toInt() and 0xFF
            if (len == 0) return sb.toString().lowercase()
            if (len and 0xC0 != 0) return null
            if (i + 1 + len > d.size) return null
            if (sb.isNotEmpty()) sb.append('.')
            sb.append(String(d, i + 1, len, Charsets.US_ASCII))
            i += 1 + len
        }
        return null
    }

    private fun questionEnd(d: ByteArray): Int {
        var i = 12
        while (i < d.size) {
            val len = d[i].toInt() and 0xFF
            if (len == 0) return minOf(i + 1 + 4, d.size)
            i += 1 + len
        }
        return d.size
    }

    /** Resposta NXDOMAIN ("domínio não existe") para a consulta. */
    fun nxdomain(q: ByteArray): ByteArray {
        val r = q.copyOf(questionEnd(q))
        r[2] = (0x80 or (q[2].toInt() and 0x79)).toByte() // QR=1, mantém opcode e RD
        r[3] = 0x83.toByte()                               // RA=1, RCODE=3
        for (i in 6..11) r[i] = 0                          // sem respostas/autoridade/adicionais
        return r
    }

    /** Monta o pacote IPv4/UDP de resposta (servidor virtual -> app). */
    fun wrapResponse(q: Query, dns: ByteArray): ByteArray {
        val total = 20 + 8 + dns.size
        val p = ByteArray(total)
        p[0] = 0x45
        p[2] = (total shr 8).toByte(); p[3] = total.toByte()
        p[6] = 0x40 // não fragmentar
        p[8] = 64   // TTL
        p[9] = 17   // UDP
        System.arraycopy(q.dstIp, 0, p, 12, 4)
        System.arraycopy(q.srcIp, 0, p, 16, 4)
        val cs = checksum(p, 0, 20)
        p[10] = (cs shr 8).toByte(); p[11] = cs.toByte()
        p[20] = 0; p[21] = 53
        p[22] = (q.srcPort shr 8).toByte(); p[23] = q.srcPort.toByte()
        val udpLen = 8 + dns.size
        p[24] = (udpLen shr 8).toByte(); p[25] = udpLen.toByte()
        // checksum UDP = 0 (opcional em IPv4)
        System.arraycopy(dns, 0, p, 28, dns.size)
        return p
    }

    private fun checksum(b: ByteArray, off: Int, len: Int): Int {
        var sum = 0L
        var i = off
        while (i < off + len - 1) {
            sum += u16(b, i)
            i += 2
        }
        if (len % 2 == 1) sum += (b[off + len - 1].toInt() and 0xFF) shl 8
        while (sum shr 16 != 0L) sum = (sum and 0xFFFF) + (sum shr 16)
        return (sum.inv() and 0xFFFF).toInt()
    }
}
