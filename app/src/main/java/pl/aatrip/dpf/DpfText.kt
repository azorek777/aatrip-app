package pl.aatrip.dpf

import pl.aatrip.trip.Format

/** Trzy wiersze widoku DPF, te same w aucie i w telefonie. */
object DpfText {

    class Rows(val burning: String, val soot: String, val details: String)

    /** @param status opis stanu połączenia, pokazywany, gdy nie ma świeżych danych. */
    fun rows(monitor: DpfMonitor, nowMs: Long, status: String): Rows {
        val reading = monitor.reading
        if (reading == null || !monitor.fresh(nowMs)) {
            return Rows(status.ifEmpty { "brak połączenia" }, "—", "—")
        }
        val soot = reading[DpfValue.SOOT_CALCULATED]
        val since = monitor.burningSinceMs

        if (since != null) {
            val minutes = (nowMs - since) / 60_000
            val start = monitor.sootAtStart?.let { " · na starcie ${grams(it)}" }.orEmpty()
            return Rows(
                "TRWA $minutes min · nie gaś silnika",
                (soot?.let { grams(it) } ?: "—") + start,
                "temp. przed / za filtrem: ${temperature(reading[DpfValue.TEMP_IN])} / " +
                    "${temperature(reading[DpfValue.TEMP_OUT])} °C",
            )
        }

        val percent = soot?.let { Format.number(it / DpfMonitor.FULL_GRAMS * 100, 0) }
        val distance = reading[DpfValue.DISTANCE_SINCE_REGEN]?.let { Format.number(it, 0) + " km" } ?: "—"
        val next = monitor.kmToNext()?.let { "następne za ok. ${Format.number(roundToTen(it), 0)} km" }
            ?: "szacunek po dłuższej jeździe"
        return Rows(
            if (reading.burning == null) "brak odczytu statusu" else "nie",
            if (soot == null) "—" else "${grams(soot)} ($percent%)",
            "od ostatniego: $distance · $next",
        )
    }

    fun grams(value: Double): String = Format.number(value, 1) + " g"

    fun temperature(value: Double?): String = value?.let { Format.number(it, 0) } ?: "—"

    private fun roundToTen(km: Double): Double = Math.round(km / 10.0) * 10.0
}
