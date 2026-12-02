package pl.aatrip.trip

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Format dziennika jazdy: jeden wiersz na odczyt, tak żeby z pliku dało się odtworzyć
 * przebieg (te same dane przez ten sam kod) i porównać odczyt z sondy z szacunkiem.
 * Czysta logika bez Androida.
 */
object LogFormat {

    /** Wolno zmieniające się parametry, w tej kolejności. */
    const val SLOW_COUNT = 8
    val NO_SLOW: List<Double?> = List(SLOW_COUNT) { null }

    const val COLUMNS = "czas;mono_ms;obroty;predkosc;maf_gs;lambda_raw;skala;obd_lph;model_lph;" +
        "powietrze_lph;uzyte_lph;nagrywa;trasa_km;trasa_l;ruch_l_na_kg;" +
        "plyn_C;dolot_C;map_kPa;obciazenie_pct;przepustnica_pct;napiecie_V;olej_C;listwa_kPa"

    const val TRIPS_COLUMNS = "start;ostatnia_aktywnosc;km;litry;litry_z_sondy;litry_z_modelu_obrotow;" +
        "powietrze_ruch_g;powietrze_bez_sondy_g;udzial_szacunku_pct;cena;korekta"

    /** Format zegara w wierszach. SimpleDateFormat nie jest bezpieczny wątkowo, więc osobny na wywołanie. */
    fun clock(ms: Long): String = SimpleDateFormat("HH:mm:ss.SSS", Locale.ROOT).format(Date(ms))

    fun stamp(ms: Long): String = SimpleDateFormat("dd.MM.yyyy HH:mm:ss", Locale.ROOT).format(Date(ms))

    /**
     * @param lambdaRaw surowa wartość z PID 24 albo null
     * @param scale bajt A z PID 4F (skala lambdy), -1 gdy nieznany
     */
    fun row(
        s: Sample,
        lambdaRaw: Int?,
        scale: Int,
        recording: Boolean,
        tripKm: Double?,
        tripLiters: Double?,
        learnedLitersPerGram: Double?,
        slow: List<Double?>,
    ): String {
        val fields = ArrayList<String>(24)
        fields += clock(s.wallMs)
        fields += s.monoMs.toString()
        fields += s.rpm.toString()
        fields += s.speedKmh.toString()
        fields += number(s.mafGramsPerSecond, 2)
        fields += lambdaRaw?.toString().orEmpty()
        fields += scale.toString()
        fields += number(s.litersPerHour, 3)
        fields += number(Trip.withoutProbe(s), 3)
        fields += number(Trip.airLitersPerHour(s.mafGramsPerSecond), 3)
        fields += number(Trip.litersPerHour(s), 3)
        fields += if (recording) "1" else "0"
        fields += number(tripKm, 3)
        fields += number(tripLiters, 4)
        fields += number(learnedLitersPerGram?.times(1000.0), 4)
        for (i in 0 until SLOW_COUNT) fields += number(slow.getOrNull(i), if (i == 5) 2 else 1)
        return fields.joinToString(";")
    }

    fun tripRow(t: Trip): String = listOf(
        stamp(t.startedAt),
        stamp(t.lastActivity),
        number(t.distanceKm, 3),
        number(t.liters, 4),
        number(t.measuredLiters, 4),
        number(t.idleModelLiters, 4),
        number(t.movingAirGrams, 0),
        number(t.unmeasuredAirGrams, 0),
        number(t.estimatedShare * 100, 0),
        number(t.pricePerLiter, 2),
        number(t.fuelFactor, 2),
    ).joinToString(";")

    /** Krótki opis trasy do zdarzeń w dzienniku. */
    fun describe(t: Trip): String =
        "km=${number(t.distanceKm, 2)} litry=${number(t.liters, 3)} " +
            "srednia=${number(t.averagePer100, 2)} z_szacunku=${number(t.estimatedShare * 100, 0)}%"

    private fun number(value: Double?, digits: Int): String =
        if (value == null || value.isNaN() || value.isInfinite()) {
            ""
        } else {
            String.format(Locale.ROOT, "%.${digits}f", value)
        }
}
