package pl.aatrip.obd

import android.bluetooth.BluetoothDevice
import android.content.Context
import android.os.SystemClock
import pl.aatrip.ble.ElmBleClient
import pl.aatrip.ble.connectAndOpen
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Skan sterownika silnika w poszukiwaniu adresu ilości wtrysku. Tylko odczyt:
 * polecenia AT, tryb 01, odczyty 22 oraz przełączenie sesji diagnostycznej
 * (1003 na czas skanu, 1001 na koniec). Działa tylko na postoju.
 *
 * Faza 1: sprawdza wszystkie adresy z [DidScan.RANGES] i zapamiętuje te, które odpowiadają.
 * Faza 2: odczytuje je w kółko, a kierowca na zmianę trzyma wolne obroty i ok. 2000 obr.
 * Wynik trafia do pliku, który dołącza eksport dziennika.
 */
class DidScanSession(
    private val context: Context,
    device: BluetoothDevice,
    /** Stan dla ekranu: duży tekst polecenia i szczegóły. */
    private val onState: (headline: String, details: String) -> Unit,
    /** Zmiana kroku w fazie 2, np. żeby zapiszczeć. */
    private val onStep: () -> Unit,
    private val onFinished: (ok: Boolean) -> Unit,
) {
    private val client = ElmBleClient(context, device) {}
    private val out = StringBuilder()
    @Volatile private var stopped = false
    private var extended = false

    private val thread = Thread {
        var ok = false
        try {
            ok = run()
        } catch (e: InterruptedException) {
            note("przerwano")
        } catch (e: Exception) {
            note("BŁĄD: $e")
            onState("Błąd", e.toString())
        } finally {
            try {
                if (extended && client.isConnected) client.send("1001", 1000)
            } catch (e: Exception) {
                // i tak zamykamy
            }
            client.close()
            save()
            onFinished(ok)
        }
    }

    fun start() = thread.start()

    fun stop() {
        stopped = true
        thread.interrupt()
    }

    private fun run(): Boolean {
        onState("Łączenie ze skanerem…", "")
        if (!client.connectAndOpen()) {
            onState("Brak skanera", "Zamknij inne aplikacje OBD i spróbuj ponownie.")
            return false
        }
        for (command in listOf("ATZ", "ATE0", "ATL0", "ATH0", "ATSP6", "ATCAF1", "ATSH7E0")) {
            client.send(command, 5000)
        }
        note("start skanu, zakresy: " + DidScan.RANGES.joinToString { DidScan.hex4(it.first) + "-" + DidScan.hex4(it.last) })

        if (!standing("Sprawdzam silnik…")) return false

        // Sesja: najpierw domyślna, a gdy sterownik odmawia, rozszerzona jak w VAG DPF.
        val probe = client.send(DidScan.command(0x208B), 1500)
        if (DidScan.data(probe, 0x208B) == null) {
            val answer = client.send("1003", 1500)
            extended = true
            note("sesja rozszerzona: ${clean(answer)}")
        } else {
            note("sesja domyślna wystarcza")
        }

        // --- Faza 1 ---
        val found = mutableListOf<Int>()
        var done = 0
        val started = SystemClock.elapsedRealtime()
        out.append("## FAZA 1: adres;dane\n")
        for (range in DidScan.RANGES) {
            for (did in range) {
                if (stopped) return false
                val answer = client.send(DidScan.command(did), 1500)
                val data = DidScan.data(answer, did)
                if (data != null) {
                    // Do fazy 2 tylko krótkie wartości liczbowe (1-4 bajty), dłuższe to opisy i tabele.
                    if (data.length <= 8) found += did
                    out.append(DidScan.hex4(did)).append(';').append(data).append('\n')
                } else if (DidScan.refusal(answer) == "7F" && !extended) {
                    // Sesja wygasła albo jest potrzebna dopiero dla części adresów.
                    client.send("1003", 1500)
                    extended = true
                }
                done++
                if (done % 64 == 0) {
                    val elapsed = (SystemClock.elapsedRealtime() - started) / 1000.0
                    val left = (elapsed / done * (DidScan.total - done)).toInt()
                    onState(
                        "Faza 1 z 2: nic nie rób",
                        "Silnik na wolnych obrotach, nie dotykaj gazu.\n" +
                            "Sprawdzono $done z ${DidScan.total} adresów, odpowiada ${found.size}.\n" +
                            "Zostało ok. ${left / 60} min ${left % 60} s.",
                    )
                }
                if (done % 512 == 0 && !standing(null)) return false
                if (!client.isConnected) {
                    note("utracono połączenie w fazie 1 przy ${DidScan.hex4(did)}")
                    onState("Połączenie przerwane", "Spróbuj ponownie.")
                    return false
                }
            }
        }
        val phase1 = (SystemClock.elapsedRealtime() - started) / 1000
        note("faza 1: ${found.size} krótkich adresów do fazy 2, czas $phase1 s")
        if (found.isEmpty()) {
            onState("Sterownik nie odpowiedział na żaden adres", "Wyślij dziennik, sprawdzę dlaczego.")
            return false
        }

        // --- Faza 2 ---
        val roundStart = SystemClock.elapsedRealtime()
        out.append("## FAZA 2: czas_ms;krok;obroty;maf_gs;adres;dane\n")
        var rpm = readRpm()
        var maf = readMaf()
        // Pierwsze przejście mierzy czas rundy; liczy się jako przygotowanie.
        onState("Faza 2 za chwilę", "Przygotuj się: aplikacja powie, kiedy dodać gazu.")
        round(found, "PRZYGOTOWANIE", rpm, maf, roundStart)
        val roundSeconds = ((SystemClock.elapsedRealtime() - roundStart) / 1000).toInt() + 1
        note("runda fazy 2: $roundSeconds s")

        val plan = DidScan.plan(roundSeconds)
        val phase2Start = SystemClock.elapsedRealtime()
        for ((index, step) in plan.withIndex()) {
            onStep()
            note("krok ${index + 1}: ${step.code}")
            val end = SystemClock.elapsedRealtime() + step.seconds * 1000L
            var position = 0
            while (SystemClock.elapsedRealtime() < end) {
                if (stopped) return false
                val left = ((end - SystemClock.elapsedRealtime()) / 1000).toInt()
                onState(
                    step.instruction,
                    "Krok ${index + 1} z ${plan.size}, zostało $left s.\nObroty: $rpm",
                )
                // Co kilka adresów świeże obroty i MAF do porównania.
                rpm = readRpm()
                maf = readMaf()
                if (rpm == 0) {
                    note("silnik zgaszony w fazie 2")
                    onState("Silnik zgaszony", "Skan przerwany. Wyślij dziennik, część danych się przyda.")
                    return false
                }
                repeat(BATCH) {
                    val did = found[position % found.size]
                    position++
                    val data = DidScan.data(client.send(DidScan.command(did), 1500), did)
                    out.append(SystemClock.elapsedRealtime() - phase2Start).append(';')
                        .append(step.code).append(';').append(rpm).append(';')
                        .append(maf?.let { String.format(Locale.ROOT, "%.2f", it) }.orEmpty()).append(';')
                        .append(DidScan.hex4(did)).append(';').append(data.orEmpty()).append('\n')
                }
                if (!client.isConnected) {
                    note("utracono połączenie w fazie 2")
                    return false
                }
            }
        }
        note("koniec skanu")
        onState("Gotowe, możesz zgasić silnik", "Wyślij dziennik z ekranu „Dziennik jazdy”.")
        return true
    }

    /** Jedno przejście przez wszystkie adresy bez poleceń dla kierowcy. */
    private fun round(found: List<Int>, code: String, rpm: Int, maf: Double?, start: Long) {
        for (did in found) {
            if (stopped) return
            val data = DidScan.data(client.send(DidScan.command(did), 1500), did)
            out.append(SystemClock.elapsedRealtime() - start).append(';').append(code).append(';')
                .append(rpm).append(';').append(maf?.let { String.format(Locale.ROOT, "%.2f", it) }.orEmpty())
                .append(';').append(DidScan.hex4(did)).append(';').append(data.orEmpty()).append('\n')
        }
    }

    /** Sprawdza, że silnik pracuje, a auto stoi. Przy ruchu przerywa skan. */
    private fun standing(message: String?): Boolean {
        message?.let { onState(it, "") }
        val rpm = readRpm()
        val speed = Obd.payloads(client.send(Obd.command(0x0D), 1500).orEmpty(), 0x0D)
            .firstOrNull()?.getOrNull(0)
        if (speed == null || rpm <= 0) {
            note("brak obrotów lub prędkości: rpm=$rpm v=$speed")
            onState("Uruchom silnik", "Skan działa tylko przy pracującym silniku i na postoju.")
            return false
        }
        if (speed > 0) {
            note("auto jedzie ($speed km/h), przerwano")
            onState("Auto jedzie, skan przerwany", "Skan wolno robić tylko na postoju.")
            return false
        }
        return true
    }

    private fun readRpm(): Int {
        val b = Obd.payloads(client.send(Obd.command(0x0C), 1500).orEmpty(), 0x0C).firstOrNull()
        return if (b != null && b.size >= 2) (b[0] * 256 + b[1]) / 4 else -1
    }

    private fun readMaf(): Double? {
        val b = Obd.payloads(client.send(Obd.command(0x10), 1500).orEmpty(), 0x10).firstOrNull()
        return if (b != null && b.size >= 2) (b[0] * 256 + b[1]) / 100.0 else null
    }

    private fun note(text: String) {
        out.append("# ").append(SimpleDateFormat("HH:mm:ss", Locale.ROOT).format(Date())).append(' ')
            .append(text).append('\n')
    }

    private fun clean(text: String?) = text?.replace('\r', '|')?.replace("\n", "") ?: "(brak)"

    private fun save() {
        try {
            File(context.filesDir, FILE_NAME).writeText(out.toString())
        } catch (e: Exception) {
            // Bez zapisu nie ma czego wysłać, ale aplikacja działa dalej.
        }
    }

    companion object {
        const val FILE_NAME = "skan_sterownika.txt"
        private const val BATCH = 8

        /** Ostatni wynik skanu albo pusty tekst. */
        fun lastResult(context: Context): String {
            val file = File(context.filesDir, FILE_NAME)
            return if (file.exists()) file.readText() else ""
        }
    }
}
