package pl.aatrip

import android.os.Handler
import android.os.Looper
import androidx.car.app.CarContext
import androidx.car.app.CarToast
import androidx.car.app.Screen
import androidx.car.app.model.Action
import androidx.car.app.model.Pane
import androidx.car.app.model.PaneTemplate
import androidx.car.app.model.Row
import androidx.car.app.model.Template
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import pl.aatrip.dpf.DpfHub
import pl.aatrip.dpf.DpfText
import pl.aatrip.trip.LiveState
import pl.aatrip.trip.TripService

/**
 * Widok DPF w samochodzie. Osobny ekran nad widokiem trasy: powrót nie zużywa
 * limitu kroków, który Android Auto nakłada na aplikacje.
 */
class CarDpfScreen(carContext: CarContext) : Screen(carContext) {

    private val handler = Handler(Looper.getMainLooper())
    private val dpfAlert = DpfAlert(carContext)

    private val tick = object : Runnable {
        override fun run() {
            dpfAlert.check()
            invalidate()
            handler.postDelayed(this, 1000)
        }
    }

    init {
        lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) {
                if (!LiveState.serviceRunning) {
                    TripService.connect(carContext)?.let {
                        CarToast.makeText(carContext, it, CarToast.LENGTH_LONG).show()
                    }
                }
                handler.postDelayed(tick, 1000)
            }

            override fun onStop(owner: LifecycleOwner) {
                handler.removeCallbacks(tick)
            }
        })
    }

    @Suppress("DEPRECATION") // setTitle i setHeaderAction działają na każdym poziomie Car API.
    override fun onGetTemplate(): Template {
        val rows = DpfHub.use(carContext) {
            DpfText.rows(it, System.currentTimeMillis(), LiveState.status)
        }

        // Stałe tytuły, żeby zmiana wartości była odświeżeniem.
        val pane = Pane.Builder()
            .addRow(row("Wypalanie", rows.burning))
            .addRow(row("Sadza w filtrze", rows.soot))
            .addRow(row("Przebieg i temperatury", rows.details))
            .addAction(
                Action.Builder()
                    .setTitle("Trasa")
                    .setOnClickListener { screenManager.pop() }
                    .build()
            )
            .build()

        return PaneTemplate.Builder(pane)
            .setTitle("AA Trip: DPF")
            .setHeaderAction(Action.BACK)
            .build()
    }

    private fun row(title: String, value: String): Row =
        Row.Builder().setTitle(title).addText(value).build()
}
