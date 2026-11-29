package pl.aatrip.dpf

/**
 * Odczyty filtra DPF ze sterownika silnika 03L906023 (1.6 TDI CAYC).
 * Zapytania UDS "22xxxx" do adresu 7E0. Adresy i przeliczniki odtworzone z ruchu
 * aplikacji VAG DPF i porównane z jej ekranem (listopad 2026).
 */
enum class DpfValue(val did: Int, private val size: Int) {
    SOOT_CALCULATED(0x208B, 2),
    SOOT_MEASURED(0x208C, 2),
    REGEN_STATUS(0x2087, 1),
    DISTANCE_SINCE_REGEN(0x208D, 4),
    TIME_SINCE_REGEN(0x2089, 4),
    TEMP_IN(0x297B, 2),
    TEMP_OUT(0x297D, 2),
    PRESSURE(0x2084, 2),
    POST_INJECTION_2(0x205F, 2),
    POST_INJECTION_3(0x20C0, 2);

    val command: String get() = "22" + hex4(did)

    /** Wartość w jednostkach docelowych albo null, gdy odpowiedź nie pasuje. */
    fun parse(response: String): Double? {
        val marker = "62" + hex4(did)
        for (line in response.split('\r', '\n')) {
            val text = line.filterNot { it == ' ' }.uppercase()
            val at = text.indexOf(marker)
            if (at < 0) continue
            val start = at + marker.length
            if (text.length < start + size * 2) continue
            val raw = text.substring(start, start + size * 2).toLongOrNull(16) ?: continue
            return convert(raw)
        }
        return null
    }

    private fun convert(raw: Long): Double = when (this) {
        SOOT_CALCULATED -> raw / 50.0 // g
        SOOT_MEASURED -> signed(raw) / 100.0 // g
        REGEN_STATUS -> raw.toDouble()
        DISTANCE_SINCE_REGEN -> raw / 10.0 // km
        TIME_SINCE_REGEN -> raw / 6000.0 // minuty
        TEMP_IN, TEMP_OUT -> raw / 16.0 - 273.15 // °C
        PRESSURE -> signed(raw) / 10.0 // hPa
        POST_INJECTION_2, POST_INJECTION_3 -> raw.toDouble() // tylko zero / nie zero
    }

    /** Dwubajtowa liczba ze znakiem. */
    private fun signed(raw: Long): Long = if (raw >= 0x8000) raw - 0x10000 else raw

    companion object {
        private fun hex4(value: Int) = value.toString(16).uppercase().padStart(4, '0')

        /** Odmowa, po której warto otworzyć rozszerzoną sesję diagnostyczną (1003). */
        fun needsExtendedSession(response: String): Boolean {
            val text = response.filterNot { it == ' ' }.uppercase()
            return listOf("7F2231", "7F227E", "7F227F").any { it in text }
        }
    }
}

/** Komplet wartości z jednej rundy odczytu. Brakujące parametry są null. */
class DpfReading(private val values: Map<DpfValue, Double>) {
    operator fun get(value: DpfValue): Double? = values[value]

    /** null, gdy nie wiadomo (brak statusu i dotrysków). */
    val burning: Boolean?
        get() {
            val signs = listOfNotNull(
                values[DpfValue.REGEN_STATUS],
                values[DpfValue.POST_INJECTION_2],
                values[DpfValue.POST_INJECTION_3],
            )
            return if (signs.isEmpty()) null else signs.any { it > 0 }
        }
}
