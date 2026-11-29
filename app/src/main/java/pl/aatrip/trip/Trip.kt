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
    /** Powietrze zassane na postoju bez działającej sondy. */
    var idleUnmeasuredAirGrams: Double = 0.0,
) {
    /** Litry na gram powietrza w ruchu: z tej trasy, a zanim będzie dość danych, założone. */
    private val movingLitersPerGram: Double
        get() = if (movingAirGrams >= MIN_MEASURED_AIR) {
            movingLiters / movingAirGrams
        } else {
            MOVING_LITERS_PER_GRAM
        }

    private val rawEstimatedLiters: Double
        get() = unmeasuredAirGrams * movingLitersPerGram + idleUnmeasuredAirGrams * IDLE_LITERS_PER_GRAM

    val liters: Double get() = (measuredLiters + rawEstimatedLiters) * fuelFactor

    val cost: Double get() = liters * pricePerLiter

    /** l/100 km; null, dopóki dystans jest zbyt mały, żeby wynik miał sens. */
    val averagePer100: Double? get() = if (distanceKm >= 0.1) liters / distanceKm * 100.0 else null

    /** Jaka część paliwa pochodzi z szacunku bez sondy (0..1). */
    val estimatedShare: Double
        get() {
            val total = measuredLiters + rawEstimatedLiters
            return if (total > 0) rawEstimatedLiters / total else 0.0
        }

    /** Przypadkowe Start/Zatrzymaj bez jazdy i bez spalania nie trafia do historii. */
    val worthKeeping: Boolean get() = distanceKm >= 0.05 || liters >= 0.01

    companion object {
        const val MIN_MEASURED_AIR = 200.0

        /*
         * Założenia na zimny start, z logu tego auta (AFR 14,5, 835 g oleju na litr):
         * w ruchu lambda 3,5, na zimnym biegu jałowym 4,7.
         */
        const val MOVING_LITERS_PER_GRAM = 1.0 / (14.5 * 3.5 * 835.0)
        const val IDLE_LITERS_PER_GRAM = 1.0 / (14.5 * 4.7 * 835.0)

        /** Chwilowe spalanie w l/h, gdy sonda nie podaje wyniku. */
        fun estimatedLitersPerHour(mafGramsPerSecond: Double, speedKmh: Int): Double =
            mafGramsPerSecond * 3600.0 *
                if (speedKmh == 0) IDLE_LITERS_PER_GRAM else MOVING_LITERS_PER_GRAM
    }
}
