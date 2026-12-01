package br.escudo.privado

import br.escudo.privado.data.EventLog
import br.escudo.privado.golpe.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class GolpeTest {

    // Pix de exemplo (BR Code estático) montado com CRC calculado
    private fun pix(key: String = "123e4567-e12b-12d1-a456-426655440000", name: String = "FULANO DE TAL", amount: String? = "10.00"): String {
        fun f(id: String, v: String) = id + "%02d".format(v.length) + v
        val acc = f("00", "br.gov.bcb.pix") + f("01", key)
        var s = f("00", "01") + f("26", acc) + f("52", "0000") + f("53", "986") +
            (amount?.let { f("54", it) } ?: "") + f("58", "BR") + f("59", name) + f("60", "SAO PAULO") + f("62", f("05", "***")) + "6304"
        s += PixQr.crc16(s)
        return s
    }

    @Test fun pixParsesAndValidatesCrc() {
        val p = PixQr.parse(pix())!!
        assertTrue(p.crcOk)
        assertEquals("FULANO DE TAL", p.name)
        assertEquals("10.00", p.amount)
        assertEquals("Chave aleatória", p.keyType)
        assertFalse(PixQr.warnings(p).any { "ALTERADO" in it })
    }

    @Test fun pixTamperedFailsCrc() {
        val tampered = pix().replace("FULANO DE TAL", "GOLPISTA LTDA")
        val p = PixQr.parse(tampered)!!
        assertFalse(p.crcOk)
        assertTrue(PixQr.warnings(p).any { "ALTERADO" in it })
    }

    @Test fun pixKeyTypes() {
        assertEquals("CPF", PixQr.keyTypeOf("12345678901"))
        assertEquals("CNPJ", PixQr.keyTypeOf("12345678000199"))
        assertEquals("Celular", PixQr.keyTypeOf("+5511999998888"))
        assertEquals("E-mail", PixQr.keyTypeOf("a@b.com"))
        assertTrue(PixQr.warnings(PixQr.parse(pix(key = "12345678901"))!!).any { "PESSOA FÍSICA" in it })
        assertNull(PixQr.parse("https://exemplo.com"))
    }

    @Test fun crcKnownVector() = assertEquals("29B1", PixQr.crc16("123456789"))

    @Test fun accessibilityParsingAndRemoval() {
        val raw = "com.evil.app/.Svc:com.google.android.marvin.talkback/.TalkBackService:com.evil.app/.Other"
        assertEquals(listOf("com.evil.app", "com.google.android.marvin.talkback"), ScreenRisk.parseAccessibility(raw))
        assertEquals("com.google.android.marvin.talkback/.TalkBackService", AccessibilityGuard.without(raw, listOf("com.evil.app")))
        assertEquals("", AccessibilityGuard.without(null, listOf("x")))
    }

    @Test fun systemWatchDetectsNewControl() {
        val old = SystemWatch.Snapshot(emptySet(), emptySet(), 1, emptySet(), "")
        val now = SystemWatch.Snapshot(setOf("com.evil"), setOf("com.mdm"), 2, setOf("Proxy CA"), "")
        val d = SystemWatch.diff(old, now)
        assertEquals(4, d.size)
        assertTrue(d[0].title.contains("ACESSIBILIDADE"))
        assertEquals(now, SystemWatch.Snapshot.decode(now.encode()))
        assertTrue(SystemWatch.diff(now, now).isEmpty())
    }

    @Test fun cell2gDetection() {
        assertTrue(CellWatch.is2gOnly(listOf("GSM")))
        assertFalse(CellWatch.is2gOnly(listOf("GSM", "LTE")))
        assertFalse(CellWatch.is2gOnly(listOf("NR")))
        assertFalse(CellWatch.is2gOnly(emptyList()))
    }

    @Test fun trackerFollowingNeedsTimeAndRepeats() {
        val h = JSONObject()
        val t = TrackerScan.Tracker("AA:BB", "AirTag", -60, true)
        val near = TrackerScan.Tracker("CC:DD", "AirTag", -60, false)
        val t0 = 1_000_000_000L
        assertTrue(TrackerScan.record(h, listOf(t, near), t0).isEmpty())
        assertTrue(TrackerScan.record(h, listOf(t), t0 + 10 * 60_000).isEmpty())
        assertTrue(TrackerScan.record(h, listOf(t), t0 + 20 * 60_000).isEmpty()) // 3 vezes, mas só 20 min
        assertEquals(1, TrackerScan.record(h, listOf(t), t0 + 35 * 60_000).size)
        assertTrue(TrackerScan.record(h, listOf(t), t0 + 40 * 60_000).isEmpty()) // não repete
        assertFalse(h.has("CC:DD")) // perto do dono não conta
    }

    @Test fun wifiListParsing() {
        val out = """
            Network Id      SSID                         Security type
            0     Casa 5G                      wpa2-psk
            3     Aeroporto Free               open
            7     Hotel  Lobby                 owe
        """.trimIndent()
        val l = WifiCleanup.parse(out)
        assertEquals(3, l.size)
        assertEquals("Aeroporto Free", l[1].ssid)
        assertTrue(l[1].open)
        assertFalse(l[0].open)
        assertEquals("7", l[2].id)
    }

    @Test fun passwordsAreStrongAndScored() {
        val p = Passwords.generate(16)
        assertEquals(16, p.length)
        assertTrue(p.any(Char::isUpperCase) && p.any(Char::isLowerCase) && p.any(Char::isDigit))
        assertTrue(Passwords.strength(p).score >= 3)
        assertEquals(0, Passwords.strength("123456").score)
        assertTrue(Passwords.strength("senha123").score <= 1)
        assertTrue(Passwords.passphrase(5).split('-').size == 6)
    }

    @Test fun hygieneRules() {
        assertNotNull(Hygiene.reason(10, 26))
        assertNotNull(Hygiene.reason(800, 33))
        assertNull(Hygiene.reason(400, 33))
        assertNull(Hygiene.reason(30, 34))
        assertEquals(31L, Hygiene.patchAgeDays("2026-01-01", LocalDate.parse("2026-02-01")))
        assertEquals(-1L, Hygiene.patchAgeDays("lixo"))
    }

    @Test fun logChainDetectsTampering() {
        val mac = { s: String -> Integer.toHexString(s.hashCode()) }
        fun chain(ciphers: List<String>): List<String> {
            var prev = ""; return ciphers.map { c -> val m = mac(prev + c); prev = m; "E:$c|$m" }
        }
        val lines = chain(listOf("aaa", "bbb", "ccc"))
        val head = lines.last().substringAfterLast('|')
        assertTrue(EventLog.verifyLines(lines, head, mac).ok)
        assertEquals(1, EventLog.verifyLines(listOf(lines[0], lines[2]), head, mac).broken) // linha apagada
        assertTrue(EventLog.verifyLines(lines.dropLast(1), head, mac).truncated) // final apagado
        val altered = lines.toMutableList().also { it[1] = it[1].replace("bbb", "bbx") }
        assertFalse(EventLog.verifyLines(altered, head, mac).ok)
        // linhas antigas sem corrente não quebram
        assertTrue(EventLog.verifyLines(listOf("123\tAV\tx") + lines, head, mac).ok)
    }

    @Test fun banksAndRemoteLists() {
        assertTrue(Banks.isSensitive("com.nu.production"))
        assertTrue(Banks.isRemoteAccess("com.anydesk.anydeskandroid"))
        assertFalse(Banks.isSensitive("com.whatsapp"))
    }
}
