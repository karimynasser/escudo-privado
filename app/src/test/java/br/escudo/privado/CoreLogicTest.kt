package br.escudo.privado

import br.escudo.privado.security.Trackers
import br.escudo.privado.vpn.Blocklist
import br.escudo.privado.vpn.Dns
import br.escudo.privado.wellbeing.FocusMode
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class CoreLogicTest {

    /** Monta uma consulta DNS tipo A para [domain]. */
    private fun dnsQuery(domain: String, id: Int = 0x1234): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        out.write(byteArrayOf((id shr 8).toByte(), id.toByte(), 0x01, 0x00, 0, 1, 0, 0, 0, 0, 0, 1))
        domain.split('.').forEach { l -> out.write(l.length); out.write(l.toByteArray()) }
        out.write(0)
        out.write(byteArrayOf(0, 1, 0, 1))
        // registro OPT (EDNS) em "adicionais"
        out.write(byteArrayOf(0, 0, 41, 0x10, 0, 0, 0, 0, 0, 0, 0))
        return out.toByteArray()
    }

    /** Embrulha o payload num pacote IPv4/UDP 10.111.222.2:40000 -> 10.111.222.1:53. */
    private fun ipPacket(payload: ByteArray): ByteArray {
        val total = 28 + payload.size
        val p = ByteArray(total)
        p[0] = 0x45; p[2] = (total shr 8).toByte(); p[3] = total.toByte(); p[8] = 64; p[9] = 17
        byteArrayOf(10, 111, 222.toByte(), 2).copyInto(p, 12)
        byteArrayOf(10, 111, 222.toByte(), 1).copyInto(p, 16)
        p[20] = (40000 shr 8).toByte(); p[21] = 40000.toByte(); p[22] = 0; p[23] = 53
        val ul = 8 + payload.size
        p[24] = (ul shr 8).toByte(); p[25] = ul.toByte()
        payload.copyInto(p, 28)
        return p
    }

    private fun checksumOk(p: ByteArray): Boolean {
        var sum = 0L
        for (i in 0 until 20 step 2) sum += ((p[i].toInt() and 0xFF) shl 8) or (p[i + 1].toInt() and 0xFF)
        while (sum shr 16 != 0L) sum = (sum and 0xFFFF) + (sum shr 16)
        return sum == 0xFFFFL
    }

    @Test fun parsesDnsQuery() {
        val pkt = ipPacket(dnsQuery("App-Measurement.com"))
        val q = Dns.parseQuery(pkt, pkt.size)
        assertNotNull(q)
        assertEquals("app-measurement.com", q!!.domain)
        assertEquals(40000, q.srcPort)
    }

    @Test fun ignoresNonDns() {
        val pkt = ipPacket(dnsQuery("x.com"))
        pkt[23] = 80 // porta de destino 80
        assertNull(Dns.parseQuery(pkt, pkt.size))
        assertNull(Dns.parseQuery(ByteArray(10), 10))
    }

    @Test fun nxdomainResponseIsWellFormed() {
        val query = dnsQuery("doubleclick.net")
        val r = Dns.nxdomain(query)
        assertEquals(0x12, r[0].toInt() and 0xFF)                 // mesmo ID
        assertEquals(0x34, r[1].toInt() and 0xFF)
        assertTrue((r[2].toInt() and 0x80) != 0)                   // QR = resposta
        assertEquals(3, r[3].toInt() and 0x0F)                     // RCODE = NXDOMAIN
        assertEquals(0, r[11].toInt())                             // ARCOUNT zerado
        assertEquals(12 + "doubleclick.net".length + 2 + 4, r.size) // só a pergunta, sem OPT
    }

    @Test fun responsePacketSwapsAddressesAndHasValidChecksum() {
        val pkt = ipPacket(dnsQuery("example.com"))
        val q = Dns.parseQuery(pkt, pkt.size)!!
        val resp = Dns.wrapResponse(q, Dns.nxdomain(q.payload))
        assertArrayEquals(byteArrayOf(10, 111, 222.toByte(), 1), resp.copyOfRange(12, 16))
        assertArrayEquals(byteArrayOf(10, 111, 222.toByte(), 2), resp.copyOfRange(16, 20))
        assertEquals(53, ((resp[20].toInt() and 0xFF) shl 8) or (resp[21].toInt() and 0xFF))
        assertEquals(40000, ((resp[22].toInt() and 0xFF) shl 8) or (resp[23].toInt() and 0xFF))
        assertTrue(checksumOk(resp))
    }

    @Test fun blocklistMatchesSubdomainsOnly() {
        val set = setOf("doubleclick.net", "app-measurement.com")
        assertTrue(Blocklist.isBlocked("doubleclick.net", set))
        assertTrue(Blocklist.isBlocked("ad.g.doubleclick.net", set))
        assertTrue(Blocklist.isBlocked("app-measurement.com.", set))
        assertFalse(Blocklist.isBlocked("notdoubleclick.net", set))
        assertFalse(Blocklist.isBlocked("google.com", set))
    }

    @Test fun parsesRemoteListFormats() {
        val text = """
            # comentário
            ads.example.com
            0.0.0.0 tracker.example.org # fim
            ||pixel.example.net^
            localhost
        """.trimIndent()
        assertEquals(listOf("ads.example.com", "tracker.example.org", "pixel.example.net"), Blocklist.parseList(text))
    }

    @Test fun focusModeSameDay() {
        val m = FocusMode(1, "Foco", 8 * 60, 12 * 60, setOf(Calendar.MONDAY), setOf("x"))
        assertTrue(m.isActive(Calendar.MONDAY, 9 * 60))
        assertFalse(m.isActive(Calendar.MONDAY, 12 * 60))
        assertFalse(m.isActive(Calendar.TUESDAY, 9 * 60))
    }

    @Test fun focusModeOvernight() {
        val m = FocusMode(1, "Dormir", 23 * 60, 7 * 60, setOf(Calendar.SUNDAY), setOf("x"))
        assertTrue(m.isActive(Calendar.SUNDAY, 23 * 60 + 30))
        assertTrue(m.isActive(Calendar.MONDAY, 6 * 60))       // madrugada de domingo para segunda
        assertFalse(m.isActive(Calendar.MONDAY, 23 * 60 + 30))
        assertFalse(m.copy(enabled = false).isActive(Calendar.SUNDAY, 23 * 60 + 30))
        assertEquals(23 * 60 + 5, FocusMode.parseTime("23:05"))
        assertNull(FocusMode.parseTime("25:00"))
    }

    @Test fun focusModeJsonRoundTrip() {
        val m = FocusMode(42, "Estudo", 60, 120, setOf(2, 3), setOf("com.a", "com.b"), false)
        assertEquals(listOf(m), FocusMode.listFromJson(FocusMode.listToJson(listOf(m))))
    }

    @Test fun detectsTrackerInDexStringTable() {
        // DEX mínimo: cabeçalho de 0x70 bytes + tabela de strings com 2 entradas
        val strings = listOf("Lcom/appsflyer/AppsFlyerLib;", "Lcom/exemplo/Main;")
        val dex = java.io.ByteArrayOutputStream()
        val header = ByteArray(0x70)
        "dex\n035\u0000".toByteArray().copyInto(header)
        fun le(v: Int, at: Int) { for (i in 0..3) header[at + i] = (v shr (8 * i)).toByte() }
        le(strings.size, 0x38); le(0x70, 0x3C)
        val idsSize = strings.size * 4
        val data = java.io.ByteArrayOutputStream()
        val offsets = mutableListOf<Int>()
        strings.forEach { s ->
            offsets += 0x70 + idsSize + data.size()
            data.write(s.length); data.write(s.toByteArray()); data.write(0)
        }
        dex.write(header)
        offsets.forEach { o -> dex.write(byteArrayOf(o.toByte(), (o shr 8).toByte(), (o shr 16).toByte(), (o shr 24).toByte())) }
        dex.write(data.toByteArray())
        val found = mutableSetOf<String>()
        Trackers.scanDex(dex.toByteArray(), found)
        assertEquals(setOf("AppsFlyer"), found)
    }
}
