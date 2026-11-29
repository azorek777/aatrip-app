package pl.aatrip

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.TextView
import android.widget.Toast
import pl.aatrip.dpf.DpfHub
import pl.aatrip.dpf.DpfText
import pl.aatrip.dpf.DpfValue
import pl.aatrip.trip.Format
import pl.aatrip.trip.LiveState

/** Podgląd DPF w telefonie i udostępnianie dziennika. */
class DpfActivity : Activity() {

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var main: TextView
    private lateinit var more: TextView

    private val refresh = object : Runnable {
        override fun run() {
            show()
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = column()
        label(root, "Filtr DPF", 26f)
        main = label(root, size = 18f)
        more = label(root)
        button(root, "Udostępnij dziennik DPF") { share() }
    }

    override fun onResume() {
        super.onResume()
        handler.post(refresh)
    }

    override fun onPause() {
        handler.removeCallbacks(refresh)
        super.onPause()
    }

    private fun show() {
        val now = System.currentTimeMillis()
        DpfHub.use(this) { monitor ->
            val status = if (LiveState.serviceRunning) LiveState.status else "rozłączono"
            val rows = DpfText.rows(monitor, now, status)
            main.text = "Wypalanie: ${rows.burning}\nSadza w filtrze: ${rows.soot}\n${rows.details}"

            val reading = monitor.reading?.takeIf { monitor.fresh(now) }
            fun value(item: DpfValue, digits: Int, unit: String): String =
                reading?.get(item)?.let { Format.number(it, digits) + unit } ?: "—"
            more.text = "Sadza zmierzona: ${value(DpfValue.SOOT_MEASURED, 2, " g")}\n" +
                "Czas od ostatniego: ${value(DpfValue.TIME_SINCE_REGEN, 0, " min")}\n" +
                "Temperatura przed filtrem: ${value(DpfValue.TEMP_IN, 0, " °C")}\n" +
                "Temperatura za filtrem: ${value(DpfValue.TEMP_OUT, 0, " °C")}\n" +
                "Różnica ciśnień: ${value(DpfValue.PRESSURE, 1, " hPa")}\n" +
                "Status ze sterownika: ${value(DpfValue.REGEN_STATUS, 0, "")}\n" +
                "Dotrysk 2 / 3 (surowo): ${value(DpfValue.POST_INJECTION_2, 0, "")} / " +
                value(DpfValue.POST_INJECTION_3, 0, "")
        }
    }

    private fun share() {
        val text = DpfHub.logText(this)
        if (text.isEmpty()) {
            Toast.makeText(this, "Dziennik jest jeszcze pusty.", Toast.LENGTH_LONG).show()
            return
        }
        val intent = Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_SUBJECT, "AA Trip: dziennik DPF")
            .putExtra(Intent.EXTRA_TEXT, text)
        startActivity(Intent.createChooser(intent, "Udostępnij dziennik DPF"))
    }
}
