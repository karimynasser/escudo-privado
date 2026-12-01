package br.escudo.privado.security

import java.text.Normalizer

/**
 * Detecta apps que usam o NOME de um app famoso (bancos, WhatsApp, gov.br...) mas não são o
 * app oficial — golpe clássico de app bancário falso.
 */
object FakeApps {
    /** nome normalizado -> pacotes oficiais */
    val OFFICIAL: Map<String, Set<String>> = mapOf(
        "whatsapp" to setOf("com.whatsapp"),
        "whatsapp business" to setOf("com.whatsapp.w4b"),
        "instagram" to setOf("com.instagram.android"),
        "facebook" to setOf("com.facebook.katana"),
        "facebook lite" to setOf("com.facebook.lite"),
        "messenger" to setOf("com.facebook.orca", "com.google.android.apps.messaging"),
        "telegram" to setOf("org.telegram.messenger", "org.telegram.messenger.web"),
        "nubank" to setOf("com.nu.production"),
        "banco do brasil" to setOf("br.com.bb.android"),
        "bradesco" to setOf("com.bradesco"),
        "santander" to setOf("com.santander.app"),
        "caixa tem" to setOf("br.gov.caixa.tem"),
        "picpay" to setOf("com.picpay"),
        "mercado pago" to setOf("com.mercadopago.wallet"),
        "inter" to setOf("br.com.intermedium"),
        "gov br" to setOf("br.gov.meugovbr"),
        "govbr" to setOf("br.gov.meugovbr"),
        "paypal" to setOf("com.paypal.android.p2pmobile"),
        "google play store" to setOf("com.android.vending"),
        "play store" to setOf("com.android.vending"),
        "chrome" to setOf("com.android.chrome"),
        "gmail" to setOf("com.google.android.gm"),
        "youtube" to setOf("com.google.android.youtube"),
        "tiktok" to setOf("com.zhiliaoapp.musically", "com.ss.android.ugc.trill"),
        "netflix" to setOf("com.netflix.mediaclient"),
        "samsung wallet" to setOf("com.samsung.android.spay"),
        "google wallet" to setOf("com.google.android.apps.walletnfcrel"),
    )

    fun normalize(label: String): String {
        val noAccents = Normalizer.normalize(label, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")
        return noAccents.lowercase().replace(Regex("[^a-z0-9 ]"), " ").replace(Regex("\\s+"), " ").trim()
    }

    /** Retorna o nome do app imitado se [label] for de um app famoso mas [pkg] não for o oficial. */
    fun impersonates(label: String, pkg: String): String? {
        val n = normalize(label)
        val official = OFFICIAL[n] ?: return null
        return if (pkg in official) null else label
    }
}
