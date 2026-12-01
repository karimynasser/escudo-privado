package br.escudo.privado

import br.escudo.privado.data.Backup
import br.escudo.privado.update.UpdateChecker
import br.escudo.privado.update.Updater
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class UpdateBackupTest {
    private val mine = "6eca173b59d75a88efc327ce45933dddfdae0d50b85efc17d3da94fe7b1bf926"
    private val other = "00".repeat(32)
    private val pkg = "br.escudo.privado"

    @Test fun acceptsSameKeyNewerVersion() {
        val v = Updater.decide(pkg, pkg, listOf(mine), listOf(mine.uppercase()), 5, 4, "ab", "AB")
        assertTrue(v.reason, v.ok)
    }

    @Test fun rejectsDifferentKey() {
        assertFalse(Updater.decide(pkg, pkg, listOf(other), listOf(mine), 5, 4, "ab", null).ok)
    }

    @Test fun rejectsDowngradeAndSameVersion() {
        assertFalse(Updater.decide(pkg, pkg, listOf(mine), listOf(mine), 4, 4, "ab", null).ok)
        assertFalse(Updater.decide(pkg, pkg, listOf(mine), listOf(mine), 3, 4, "ab", null).ok)
    }

    @Test fun rejectsHashMismatchOtherPackageAndUnreadable() {
        assertFalse(Updater.decide(pkg, pkg, listOf(mine), listOf(mine), 5, 4, "ab", "cd").ok)
        assertFalse(Updater.decide("com.evil", pkg, listOf(mine), listOf(mine), 5, 4, "ab", null).ok)
        assertFalse(Updater.decide(null, pkg, listOf(mine), listOf(mine), 5, 4, "ab", null).ok)
        assertFalse(Updater.decide(pkg, pkg, emptyList(), listOf(mine), 5, 4, "ab", null).ok)
    }

    @Test fun downloadHostsAreRestricted() {
        assertTrue(Updater.isAllowedUrl("https://github.com/u/r/releases/download/v3.1/a.apk"))
        assertTrue(Updater.isAllowedUrl("https://objects.githubusercontent.com/x"))
        assertFalse(Updater.isAllowedUrl("http://github.com/u/r/a.apk"))
        assertFalse(Updater.isAllowedUrl("https://github.com.evil.io/a.apk"))
        assertFalse(Updater.isAllowedUrl("https://evil.com/github.com/a.apk"))
    }

    @Test fun parsesGithubDigest() {
        assertEquals(mine, UpdateChecker.parseDigest("sha256:$mine"))
        assertNull(UpdateChecker.parseDigest("md5:abc"))
        assertNull(UpdateChecker.parseDigest(null))
    }

    @Test fun backupRoundTripAndWrongPassword() {
        val enc = Backup.encrypt("""{"a":1}""", "senha-forte-123".toCharArray())
        assertEquals("""{"a":1}""", Backup.decrypt(enc, "senha-forte-123".toCharArray()))
        try { Backup.decrypt(enc, "errada!!".toCharArray()); fail() } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("Senha"))
        }
        // arquivo adulterado
        val j = JSONObject(enc); j.put("data", j.getString("data").replaceRange(0, 2, "AA"))
        try { Backup.decrypt(j.toString(), "senha-forte-123".toCharArray()); fail() } catch (_: IllegalArgumentException) {}
    }

    @Test fun backupExcludesDeviceSpecificKeys() {
        val all = JSONObject().put("bl_custom", "x").put("vpn_consented", true).put("flag_x", "d").put("limits", "a=1").put("onboarded", true)
        val f = Backup.filter(all)
        assertTrue(f.has("bl_custom")); assertTrue(f.has("limits"))
        assertFalse(f.has("vpn_consented")); assertFalse(f.has("flag_x")); assertFalse(f.has("onboarded"))
    }
}
