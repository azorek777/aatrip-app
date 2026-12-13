package pl.aatrip

import android.annotation.SuppressLint
import android.app.Activity
import android.bluetooth.BluetoothManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.WindowManager
import android.widget.Button
import android.widget.TextView
import pl.aatrip.obd.DidScan
import pl.aatrip.obd.DidScanSession
import pl.aatrip.trip.LiveState
import pl.aatrip.trip.TripLog
import pl.aatrip.trip.TripService

/** Skan sterownika jednym przyciskiem, z poleceniami dla kierowcy na ekranie. */
@SuppressLint("MissingPermission") // uprawnienie sprawdzamy w start()
class ScanActivity : Activity() {

    private val handler = Handler(Looper.getMainLooper())
    private var session: DidScanSession? = null
    private var tone: ToneGenerator? = null

    private lateinit var headline: TextView
    private lateinit var details: TextView
    private lateinit var action: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val root = column()
        label(root, "Skan sterownika", 26f)
        label(
            root,
            "Szuka adresu, pod którym sterownik podaje ilość wtrysku. Tylko odczyt, niczego nie zmienia.\n\n" +
                "1. Auto stoi, luz, ręczny zaciągnięty, silnik rozgrzany i pracuje.\n" +
                "2. Naciśnij Start i trzymaj telefon tak, żeby widzieć ekran.\n" +
                "3. Faza 1 (ok. 10-15 min): nic nie rób, postęp i pozostały czas widać na ekranie.\n" +
                "4. Faza 2 (ok. 3-6 min): rób to, co pokazuje duży napis. Każdą zmianę kroku usłyszysz.\n" +
                "5. Po komunikacie „Gotowe” wyślij dziennik z ekranu „Dziennik jazdy”.",
        )
        action = button(root, "Start skanu") {
            if (session != null) session?.stop() else if (!LiveState.diagnosticsRunning) start()
        }
        headline = label(root, "", 30f)
        details = label(root, "", 18f)
    }

    override fun onDestroy() {
        session?.stop()
        tone?.release()
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private fun start() {
        val settings = AppSettings(this)
        val address = settings.scannerAddress
        val adapter = getSystemService(BluetoothManager::class.java).adapter
        val problem = when {
            LiveState.diagnosticsRunning -> "Diagnostyka jeszcze trwa, zamknij ją."
            address == null -> "Najpierw wybierz skaner na ekranie głównym."
            !TripService.hasBluetoothPermission(this) -> "Brak uprawnienia Bluetooth."
            adapter == null || !adapter.isEnabled -> "Włącz Bluetooth."
            else -> null
        }
        if (problem != null || address == null || adapter == null) {
            headline.text = problem.orEmpty()
            return
        }
        LiveState.diagnosticsRunning = true
        action.text = "Przerwij skan"
        // Skaner obsługuje jedno połączenie, więc najpierw zwalniamy je z usługi.
        val wait = if (LiveState.serviceRunning) {
            TripService.disconnect(this)
            headline.text = "Rozłączam nagrywanie…"
            4000L
        } else {
            0L
        }
        handler.postDelayed({ begin(adapter.getRemoteDevice(address)) }, wait)
    }

    private fun begin(device: android.bluetooth.BluetoothDevice) {
        TripLog.event(this, "skan sterownika: start")
        tone = try {
            ToneGenerator(AudioManager.STREAM_MUSIC, 100)
        } catch (e: Exception) {
            null
        }
        session = DidScanSession(
            context = applicationContext,
            device = device,
            onState = { big, small -> runOnUiThread { headline.text = big; details.text = small } },
            onStep = { tone?.startTone(ToneGenerator.TONE_PROP_BEEP2, 400) },
            onFinished = { ok ->
                LiveState.diagnosticsRunning = false
                TripLog.event(applicationContext, "skan sterownika: " + if (ok) "zakończony" else "przerwany")
                runOnUiThread {
                    session = null
                    action.text = "Start skanu"
                    tone?.startTone(ToneGenerator.TONE_PROP_ACK, 600)
                }
            },
        ).also { it.start() }
    }
}
