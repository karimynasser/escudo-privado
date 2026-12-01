package br.escudo.privado.wellbeing

import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar

/** Modos Foco / Hora de dormir: bloqueiam apps escolhidos em horários definidos. */
data class FocusMode(
    val id: Long,
    val name: String,
    val startMin: Int,          // minutos desde 00:00
    val endMin: Int,
    val days: Set<Int>,         // Calendar.SUNDAY(1) .. Calendar.SATURDAY(7)
    val apps: Set<String>,
    val enabled: Boolean = true,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("name", name).put("start", startMin).put("end", endMin)
        .put("days", JSONArray(days.toList())).put("apps", JSONArray(apps.toList())).put("on", enabled)

    val timeText: String get() = "${fmt(startMin)}–${fmt(endMin)}"

    companion object {
        fun fmt(m: Int) = "%02d:%02d".format(m / 60, m % 60)

        fun parseTime(s: String): Int? {
            val p = s.trim().split(':')
            if (p.size != 2) return null
            val h = p[0].toIntOrNull() ?: return null
            val m = p[1].toIntOrNull() ?: return null
            return if (h in 0..23 && m in 0..59) h * 60 + m else null
        }

        fun fromJson(o: JSONObject): FocusMode {
            val d = o.getJSONArray("days"); val a = o.getJSONArray("apps")
            return FocusMode(
                o.getLong("id"), o.getString("name"), o.getInt("start"), o.getInt("end"),
                (0 until d.length()).map { d.getInt(it) }.toSet(),
                (0 until a.length()).map { a.getString(it) }.toSet(),
                o.optBoolean("on", true),
            )
        }

        fun listFromJson(s: String): List<FocusMode> = try {
            val a = JSONArray(s); (0 until a.length()).map { fromJson(a.getJSONObject(it)) }
        } catch (_: Exception) { emptyList() }

        fun listToJson(l: List<FocusMode>): String = JSONArray(l.map { it.toJson() }).toString()

        val DAY_NAMES = listOf(
            Calendar.MONDAY to "Seg", Calendar.TUESDAY to "Ter", Calendar.WEDNESDAY to "Qua",
            Calendar.THURSDAY to "Qui", Calendar.FRIDAY to "Sex", Calendar.SATURDAY to "Sáb", Calendar.SUNDAY to "Dom",
        )

        fun prevDay(day: Int) = if (day == Calendar.SUNDAY) Calendar.SATURDAY else day - 1
    }

    /**
     * Está ativo em [day] (Calendar.DAY_OF_WEEK) às [minute]?
     * Para horários que viram a noite (ex.: 23:00–07:00), a madrugada conta como o dia de início.
     */
    fun isActive(day: Int, minute: Int): Boolean {
        if (!enabled) return false
        return if (startMin <= endMin) {
            day in days && minute >= startMin && minute < endMin
        } else {
            (day in days && minute >= startMin) || (prevDay(day) in days && minute < endMin)
        }
    }

    fun isActiveNow(): Boolean {
        val c = Calendar.getInstance()
        return isActive(c.get(Calendar.DAY_OF_WEEK), c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE))
    }
}
