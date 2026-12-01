package br.escudo.privado.golpe

/** Listas de apps usadas pela proteção contra golpes bancários. */
object Banks {
    /** Bancos, carteiras, Pix e governo mais usados no Brasil (pacotes oficiais). */
    val SENSITIVE: Map<String, String> = linkedMapOf(
        "com.nu.production" to "Nubank",
        "br.com.bb.android" to "Banco do Brasil",
        "com.itau" to "Itaú",
        "com.itau.empresas" to "Itaú Empresas",
        "br.com.itau.personnalite" to "Itaú Personnalité",
        "com.bradesco" to "Bradesco",
        "br.com.bradesco.next" to "next",
        "com.santander.app" to "Santander",
        "br.com.gabba.Caixa" to "Caixa",
        "br.gov.caixa.tem" to "Caixa Tem",
        "br.com.intermedium" to "Inter",
        "com.c6bank.app" to "C6 Bank",
        "com.picpay" to "PicPay",
        "com.mercadopago.wallet" to "Mercado Pago",
        "br.com.original.bank" to "Banco Original",
        "com.btg.pactual.banking" to "BTG",
        "br.com.xp.carteira" to "XP",
        "br.com.sicredi.app" to "Sicredi",
        "br.com.sicoob.sisbr" to "Sicoob",
        "br.com.banrisul" to "Banrisul",
        "br.com.bancopan.cartoes" to "Banco Pan",
        "br.com.neon" to "Neon",
        "com.pagseguro.pagbank" to "PagBank",
        "br.com.uol.ps.myaccount" to "PagBank",
        "com.recargapay.android" to "RecargaPay",
        "br.gov.meugovbr" to "gov.br",
        "br.gov.fazenda.receita.irpf" to "Receita Federal",
        "com.paypal.android.p2pmobile" to "PayPal",
        "com.samsung.android.spay" to "Samsung Wallet",
        "com.google.android.apps.walletnfcrel" to "Google Wallet",
    )

    /** Apps de acesso remoto: usados no golpe da "central falsa" para controlar o celular da vítima. */
    val REMOTE_ACCESS: Map<String, String> = linkedMapOf(
        "com.anydesk.anydeskandroid" to "AnyDesk",
        "com.teamviewer.quicksupport.market" to "TeamViewer QuickSupport",
        "com.teamviewer.teamviewer.market.mobile" to "TeamViewer",
        "com.teamviewer.host.market" to "TeamViewer Host",
        "com.carriez.flutter_hbb" to "RustDesk",
        "com.sand.airdroid" to "AirDroid",
        "com.sand.airdroidbiz" to "AirDroid Business",
        "com.sand.airmirror" to "AirMirror",
        "com.splashtop.remote.pad.v2" to "Splashtop",
        "com.splashtop.streamer.csrs" to "Splashtop SOS",
        "com.rsupport.mvagent" to "Mobizen",
        "com.remotepc.viewer" to "RemotePC",
        "com.zoho.assist.agent" to "Zoho Assist",
        "com.logmein.rescuemobile" to "LogMeIn Rescue",
        "com.realvnc.viewer.android" to "VNC Viewer",
        "com.microsoft.rdc.androidx" to "Área de Trabalho Remota",
        "com.google.chromeremotedesktop" to "Chrome Remote Desktop",
    )

    /** Instalador de pacotes do sistema (abrir durante uma ligação = alguém mandou instalar algo). */
    val INSTALLERS = setOf(
        "com.google.android.packageinstaller", "com.android.packageinstaller",
        "com.samsung.android.packageinstaller",
    )

    fun isSensitive(pkg: String?) = pkg != null && pkg in SENSITIVE
    fun isRemoteAccess(pkg: String?) = pkg != null && pkg in REMOTE_ACCESS
    fun isInstaller(pkg: String?) = pkg != null && pkg in INSTALLERS
    fun name(pkg: String) = SENSITIVE[pkg] ?: REMOTE_ACCESS[pkg] ?: pkg
}
