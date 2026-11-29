package pl.aatrip

import androidx.car.app.CarContext
import androidx.car.app.CarToast
import pl.aatrip.dpf.DpfHub

/** Dymek na ekranie w aucie, gdy zaczyna się albo kończy wypalanie. */
class DpfAlert(private val carContext: CarContext) {

    fun check() {
        val burning = DpfHub.use(carContext) { it.burning }
        if (burning == shown) return
        shown = burning
        val text = if (burning) "Wypalanie DPF: nie gaś silnika" else "Wypalanie DPF już nie trwa"
        CarToast.makeText(carContext, text, CarToast.LENGTH_LONG).show()
    }

    private companion object {
        /** Wspólne dla obu ekranów, żeby nie powtarzać komunikatu po przełączeniu. */
        var shown = false
    }
}
