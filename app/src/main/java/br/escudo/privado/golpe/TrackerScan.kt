package br.escudo.privado.golpe

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.os.Handler
import android.os.ParcelUuid
import androidx.core.content.ContextCompat
import br.escudo.privado.data.EventLog
import br.escudo.privado.data.Notifs
import org.json.JSONObject

/**
 * Detecta rastreadores Bluetooth (AirTag, Galaxy SmartTag, Tile, rede Encontre Meu Dispositivo)
 * que podem ter sido escondidos na sua bolsa ou carro. Um rastreador visto várias vezes ao longo
 * de mais de 30 minutos está "andando com você".
 */
object TrackerScan {

    data class Tracker(val id: String, val kind: String, val rssi: Int, val awayFromOwner: Boolean)

    private val SMARTTAG = ParcelUuid.fromString("0000FD5A-0000-1000-8000-00805F9B34FB")
    private val TILE_A = ParcelUuid.fromString("0000FEED-0000-1000-8000-00805F9B34FB")
    private val TILE_B = ParcelUuid.fromString("0000FEEC-0000-1000-8000-00805F9B34FB")
    private val DULT = ParcelUuid.fromString("0000FCB2-0000-1000-8000-00805F9B34FB")

    const val FOLLOW_MIN_SIGHTINGS = 3
    const val FOLLOW_MIN_SPAN_MS = 30 * 60_000L

    /** Pura: classifica pelo conteúdo do anúncio BLE. */
    fun classify(appleData: ByteArray?, serviceUuids: Collection<ParcelUuid>, serviceDataUuids: Collection<ParcelUuid>): Pair<String, Boolean>? {
        if (appleData != null && appleData.size >= 2 && appleData[0] == 0x12.toByte())
            return "AirTag / rede Buscar da Apple" to (appleData[1] == 0x19.toByte())
        val all = serviceUuids + serviceDataUuids
        return when {
            SMARTTAG in all -> "Galaxy SmartTag" to true
            TILE_A in all || TILE_B in all -> "Tile" to true
            DULT in all -> "Rastreador (Encontre Meu Dispositivo / padrão DULT)" to true
            else -> null
        }
    }

    fun hasPermission(c: Context) =
        ContextCompat.checkSelfPermission(c, Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(c, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /** Varre por [ms] milissegundos e entrega os rastreadores encontrados. */
    @SuppressLint("MissingPermission")
    fun scan(c: Context, h: Handler, ms: Long, done: (List<Tracker>?) -> Unit) {
        if (!hasPermission(c)) { done(null); return }
        val scanner = c.getSystemService(BluetoothManager::class.java)?.adapter?.takeIf { it.isEnabled }?.bluetoothLeScanner
        if (scanner == null) { done(null); return }
        val found = LinkedHashMap<String, Tracker>()
        val cb = object : ScanCallback() {
            override fun onScanResult(type: Int, r: ScanResult) {
                val rec = r.scanRecord ?: return
                val k = classify(rec.getManufacturerSpecificData(0x004C), rec.serviceUuids.orEmpty(), rec.serviceData?.keys.orEmpty()) ?: return
                found[r.device.address] = Tracker(r.device.address, k.first, r.rssi, k.second)
            }
        }
        try {
            scanner.startScan(null, ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_BALANCED).build(), cb)
        } catch (_: Exception) { done(null); return }
        h.postDelayed({
            try { scanner.stopScan(cb) } catch (_: Exception) {}
            done(found.values.toList())
        }, ms)
    }

    /** Pura: atualiza o histórico de avistamentos e devolve os que estão "seguindo" agora. */
    fun record(history: JSONObject, seen: List<Tracker>, now: Long): List<Tracker> {
        // limpa o que não aparece há 2 horas
        history.keys().asSequence().toList().forEach { k ->
            if (now - history.getJSONObject(k).optLong("last") > 2 * 3_600_000L) history.remove(k)
        }
        val following = mutableListOf<Tracker>()
        seen.filter { it.awayFromOwner }.forEach { t ->
            val o = history.optJSONObject(t.id) ?: JSONObject().put("first", now).put("n", 0).put("kind", t.kind)
            o.put("last", now).put("n", o.optInt("n") + 1)
            history.put(t.id, o)
            if (o.optInt("n") >= FOLLOW_MIN_SIGHTINGS && now - o.optLong("first") >= FOLLOW_MIN_SPAN_MS && !o.optBoolean("alerted")) {
                o.put("alerted", true)
                following += t
            }
        }
        return following
    }

    fun backgroundScan(c: Context, h: Handler) {
        scan(c, h, 12_000) { list ->
            if (list == null) return@scan
            val gs = GolpeSettings(c)
            val hist = try { JSONObject(gs.str("trackers") ?: "{}") } catch (_: Exception) { JSONObject() }
            val follow = record(hist, list, System.currentTimeMillis())
            gs.putStr("trackers", hist.toString())
            follow.forEach { t ->
                EventLog.add(c, EventLog.SCAM, "RASTREADOR andando com você: ${t.kind} (${t.id})")
                Notifs.alert(c, 2970 + (t.id.hashCode() and 0x1F), "Rastreador seguindo você: ${t.kind}",
                    "Um rastreador longe do dono está perto de você há mais de 30 minutos. Procure na bolsa, roupas e carro. " +
                        "Abra o app > Rastreadores para procurar pelo sinal.")
            }
        }
    }
}
