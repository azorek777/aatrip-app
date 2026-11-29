package pl.aatrip.dpf

/** Śledzi przebieg wypalania i tempo przybywania sadzy. Czysta logika. */
class DpfMonitor(anchor: Anchor? = null) {

    /** Punkt odniesienia po ostatnim wypalaniu: przebieg i sadza. */
    data class Anchor(val distanceKm: Double, val sootGrams: Double)

    enum class Event { STARTED, ENDED, INTERRUPTED }

    var anchor: Anchor? = anchor
        private set

    var reading: DpfReading? = null
        private set

    var updatedMs = 0L
        private set

    /** Kiedy zaczęło się trwające wypalanie; null, gdy nie trwa. */
    var burningSinceMs: Long? = null
        private set

    var sootAtStart: Double? = null
        private set

    private var lastBurningMs = 0L

    val burning: Boolean get() = burningSinceMs != null

    fun update(new: DpfReading, nowMs: Long): Event? {
        reading = new
        updatedMs = nowMs
        updateAnchor(new)

        when (new.burning) {
            true -> {
                lastBurningMs = nowMs
                if (burningSinceMs == null) {
                    burningSinceMs = nowMs
                    sootAtStart = new[DpfValue.SOOT_CALCULATED]
                    return Event.STARTED
                }
            }
            // Dotryski potrafią na chwilę zniknąć, np. przy hamowaniu silnikiem.
            false -> if (burning && nowMs - lastBurningMs >= END_AFTER_MS) {
                burningSinceMs = null
                return Event.ENDED
            }
            null -> Unit
        }
        return null
    }

    /** Silnik zgaszony. */
    fun engineOff(): Event? {
        if (!burning) return null
        burningSinceMs = null
        return Event.INTERRUPTED
    }

    /** Czy odczyt jest na tyle świeży, żeby go pokazywać jako bieżący. */
    fun fresh(nowMs: Long): Boolean = reading != null && nowMs - updatedMs <= STALE_AFTER_MS

    /** Szacowany dystans do kolejnego wypalania; null, dopóki jest za mało danych. */
    fun kmToNext(): Double? {
        val from = anchor ?: return null
        val now = reading ?: return null
        val distance = now[DpfValue.DISTANCE_SINCE_REGEN] ?: return null
        val soot = now[DpfValue.SOOT_CALCULATED] ?: return null
        val km = distance - from.distanceKm
        val grams = soot - from.sootGrams
        if (burning || km < MIN_KM || grams < MIN_GRAMS) return null
        return ((FULL_GRAMS - soot) / (grams / km)).coerceIn(0.0, 2000.0)
    }

    private fun updateAnchor(new: DpfReading) {
        val distance = new[DpfValue.DISTANCE_SINCE_REGEN] ?: return
        val soot = new[DpfValue.SOOT_CALCULATED] ?: return
        val old = anchor
        // Cofnięty licznik albo duży spadek sadzy oznacza, że było wypalanie.
        if (old == null || distance < old.distanceKm - 0.5 || soot < old.sootGrams - 3.0) {
            anchor = Anchor(distance, soot)
        }
    }

    companion object {
        /** Próg przyjmowany przez VAG DPF jako 100%. Do potwierdzenia pierwszym wypalaniem. */
        const val FULL_GRAMS = 24.0
        const val END_AFTER_MS = 60_000L
        const val STALE_AFTER_MS = 20_000L
        const val MIN_KM = 20.0
        const val MIN_GRAMS = 0.3
    }
}
