package br.escudo.privado

import br.escudo.privado.security.DnsHijack
import br.escudo.privado.security.FakeApps
import br.escudo.privado.security.LinkCheck
import br.escudo.privado.security.Pwned
import br.escudo.privado.security.Stalkerware
import br.escudo.privado.update.UpdateChecker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SecurityLogicTest {

    @Test fun phishingLookalikeIsFlagged() {
        val r = LinkCheck.analyze("http://nubank-seguranca-atualizar.top/login", emptySet())
        assertEquals(LinkCheck.Verdict.DANGEROUS, r.verdict)
    }

    @Test fun officialBankDomainIsNotFlaggedAsLookalike() {
        val r = LinkCheck.analyze("https://www.nubank.com.br/cartao", setOf("evil.com"))
        assertEquals(LinkCheck.Verdict.SAFE, r.verdict)
    }

    @Test fun threatListMatchesSubdomain() {
        val r = LinkCheck.analyze("https://login.evil-phish.com/x", setOf("evil-phish.com"))
        assertEquals(LinkCheck.Verdict.DANGEROUS, r.verdict)
    }

    @Test fun punycodeAndIpAreSuspicious() {
        assertTrue(LinkCheck.analyze("https://xn--nubnk-3qa.com", emptySet()).verdict >= LinkCheck.Verdict.SUSPICIOUS)
        assertTrue(LinkCheck.analyze("http://192.168.0.10/pix", emptySet()).verdict >= LinkCheck.Verdict.SUSPICIOUS)
    }

    @Test fun extractsUrlsFromMessage() {
        val urls = LinkCheck.extractUrls("Seu pacote foi taxado, pague em https://correios-taxa.xyz/pagar. Ou www.exemplo.com.br!")
        assertEquals(listOf("https://correios-taxa.xyz/pagar", "www.exemplo.com.br"), urls)
    }

    @Test fun fakeAppDetection() {
        assertEquals("WhatsApp", FakeApps.impersonates("WhatsApp", "com.whatsapp.plus.mod"))
        assertNull(FakeApps.impersonates("WhatsApp", "com.whatsapp"))
        assertEquals("Itaú Empresas".let { null }, FakeApps.impersonates("Itaú Empresas", "com.itau.empresas"))
        assertEquals("Banco do Brasil", FakeApps.impersonates("Banco do Brasil", "br.com.fake.bb"))
        assertEquals("gov br", FakeApps.normalize("gov.br"))
    }

    @Test fun pwnedResponseParsing() {
        val resp = "0018A45C4D1DEF81644B54AB7F969B88D65:1\r\n00D4F6E8FA6EECAD2A3AA415EEC418D38EC:2\r\n"
        assertEquals(2, Pwned.countInResponse(resp, "00d4f6e8fa6eecad2a3aa415eec418d38ec"))
        assertEquals(0, Pwned.countInResponse(resp, "FFFF"))
        assertEquals("5BAA61E4C9B93F3F0682250B6CF8331B7EE68FD8", Pwned.sha1("password"))
    }

    @Test fun stalkerwareYamlParsing() {
        val yaml = """
            - name: SpyApp
              names:
              - SpyApp Pro
              type: stalkerware
              packages:
              - com.spy.app
              - com.spy.app2
              certificates:
              - AB:CD:EF
              websites:
              - spyapp.com
              c2:
                ips:
                - 1.2.3.4
                domains:
                - api.spyapp.net
            - name: Other
              packages:
              - org.other.spy
        """.trimIndent()
        val ioc = Stalkerware.parseYaml(yaml)
        assertEquals("SpyApp", ioc.packages["com.spy.app2"])
        assertEquals("Other", ioc.packages["org.other.spy"])
        assertEquals("SpyApp", ioc.certs["ABCDEF"])
        assertEquals("SpyApp", ioc.domains["api.spyapp.net"])
        assertEquals("SpyApp", ioc.domains["spyapp.com"])
        assertFalse(ioc.packages.containsKey("SpyApp Pro"))
        assertFalse(ioc.domains.containsKey("1.2.3.4"))
    }

    @Test fun versionComparison() {
        assertTrue(UpdateChecker.isNewer("v3.1", "3.0"))
        assertTrue(UpdateChecker.isNewer("3.0.1", "3.0"))
        assertFalse(UpdateChecker.isNewer("v3.0", "3.0"))
        assertFalse(UpdateChecker.isNewer("2.9", "3.0"))
        assertTrue(UpdateChecker.isValidRepo("usuario/escudo-privado"))
        assertFalse(UpdateChecker.isValidRepo("https://github.com/x"))
    }

    @Test fun privateIpDetection() {
        assertTrue(DnsHijack.isPrivate("192.168.1.1"))
        assertTrue(DnsHijack.isPrivate("10.0.0.5"))
        assertTrue(DnsHijack.isPrivate("172.20.1.1"))
        assertFalse(DnsHijack.isPrivate("142.250.78.4"))
    }
}
