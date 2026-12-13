package pl.aatrip.trip

/** Jedna trasa. Czysta logika bez zależności od Androida. */
data class Trip(
    /** Czas rozpoczęcia (ms od 1970), jednocześnie identyfikator. */
    val startedAt: Long,
    /** Ostatni odczyt z pracującego silnika. Od niego liczy się próg wznowienia. */
    var lastActivity: Long,
    /** Cena i korekta z dnia przejazdu, żeby historia nie zmieniała się wstecz. */
    val pricePerLiter: Double,
    val fuelFactor: Double,
    var activeSeconds: Double = 0.0,
    var distanceKm: Double = 0.0,
    /** Paliwo policzone w chwilach, gdy sonda lambda podawała wynik. */
    var measuredLiters: Double = 0.0,
    var measuredAirGrams: Double = 0.0,
    /** Powietrze zassane w ruchu, gdy sonda jeszcze nie działała (zimny silnik). */
    var unmeasuredAirGrams: Double = 0.0,
    var paused: Boolean = true,
    /** Część pomiarów z jazdy, bo na postoju mieszanka jest dużo uboższa. */
    var movingLiters: Double = 0.0,
    var movingAirGrams: Double = 0.0,
    /** Paliwo z minimum zależnego od obrotów: postój i toczenie. */
    var idleModelLiters: Double = 0.0,
) {
    /** Litry na gram powietrza w ruchu: z tej trasy, a zanim będzie dość danych, założone. */
    private val movingLitersPerGram: Double
        get() = (learnedLitersPerGram ?: MOVING_LITERS_PER_GRAM) * MOVING_PROBE_FACTOR

    /** Proporcja nauczona z pomiarów w ruchu na tej trasie; null, dopóki jest ich za mało. */
    val learnedLitersPerGram: Double?
        get() = if (movingAirGrams >= MIN_MEASURED_AIR) movingLiters / movingAirGrams else null

    private val rawEstimatedLiters: Double
        get() = unmeasuredAirGrams * movingLitersPerGram + idleModelLiters

    val liters: Double get() = (measuredLiters + rawEstimatedLiters) * fuelFactor

    val cost: Double get() = liters * pricePerLiter

    /** l/100 km; null, dopóki dystans jest zbyt mały, żeby wynik miał sens. */
    val averagePer100: Double? get() = if (distanceKm >= 0.1) liters / distanceKm * 100.0 else null

    /** Jaka część paliwa pochodzi z szacunku, a nie z odczytu sondy (0..1). */
    val estimatedShare: Double
        get() {
            val total = measuredLiters + rawEstimatedLiters
            return if (total > 0) rawEstimatedLiters / total else 0.0
        }

    /** Przypadkowe Start/Zatrzymaj bez jazdy i bez spalania nie trafia do historii. */
    val worthKeeping: Boolean get() = distanceKm >= 0.05 || liters >= 0.01

    companion object {
        const val MIN_MEASURED_AIR = 200.0

        /** Założenie dla jazdy bez sondy: lambda 3,5, AFR 14,5, 835 g oleju na litr. */
        const val MOVING_LITERS_PER_GRAM = 1.0 / (14.5 * 3.5 * 835.0)

        /**
         * Korekta wyniku z MAF i lambdy w jeździe. Jazda 13.12.2026 (9 km, 79% z sondy):
         * deska 7,0, aplikacja 6,42, przy zgodnym postoju. Do zastąpienia ilością wtrysku.
         */
        const val MOVING_PROBE_FACTOR = 1.09

        /** Poniżej tej prędkości obowiązuje minimum zależne od obrotów. */
        const val SLOW_KMH = 10

        /**
         * Najmniejsze spalanie pracującego silnika w l/h, dopasowane do deski tego auta:
         * ok. 0,6 na ciepłym biegu jałowym (700-780 obr.) i ok. 0,9 na zimnym (ok. 1000 obr.).
         */
        fun idleLitersPerHour(rpm: Int): Double =
            (0.60 + (rpm - 780) * 0.0015).coerceIn(0.60, 0.95)

        /** Spalanie wynikające tylko z przepływu powietrza przy lambdzie 3,5, w l/h. */
        fun airLitersPerHour(mafGramsPerSecond: Double): Double =
            mafGramsPerSecond * 3600.0 * MOVING_LITERS_PER_GRAM

        /** Spalanie, jakie przyjęlibyśmy dla odczytu, gdyby sonda lambda nie działała. */
        fun withoutProbe(s: Sample): Double =
            if (s.speedKmh == 0) {
                idleLitersPerHour(s.rpm)
            } else {
                airLitersPerHour(s.mafGramsPerSecond) * MOVING_PROBE_FACTOR
            }

        /** Spalanie przyjęte dla jednego odczytu, w l/h. */
        fun litersPerHour(s: Sample): Double {
            val measured = s.litersPerHour
            return when {
                measured == null -> withoutProbe(s)
                // Zero to odcięcie paliwa, tam minimum nie obowiązuje.
                measured > 0 && s.speedKmh < SLOW_KMH -> maxOf(measured, idleLitersPerHour(s.rpm))
                else -> measured * MOVING_PROBE_FACTOR
            }
        }
    }
}
