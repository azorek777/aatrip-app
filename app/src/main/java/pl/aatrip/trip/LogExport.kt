package pl.aatrip.trip

import android.content.Context
import android.os.Build
import pl.aatrip.AppSettings
import pl.aatrip.dpf.DpfHub
import pl.aatrip.obd.DidScanSession
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Składa jeden plik tekstowy do wysłania: trasy, dziennik jazdy i dziennik DPF. */
object LogExport {

    fun build(context: Context): File {
        TripLog.event(context, "eksport dziennika")
        val dir = File(context.cacheDir, "share").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val name = "aatrip_dziennik_" + SimpleDateFormat("yyyyMMdd_HHmm", Locale.ROOT).format(Date()) + ".txt"
        val file = File(dir, name)

        val settings = AppSettings(context)
        val version = try {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        } catch (e: Exception) {
            "?"
        }
        val trips = TripRepository.use(context) { listOfNotNull(it.current) + it.history }

        file.bufferedWriter(Charsets.UTF_8).use { w ->
            w.write("# AA Trip, dziennik eksportowany ${LogFormat.stamp(System.currentTimeMillis())}\n")
            w.write("# wersja=$version telefon=${Build.MODEL} android=${Build.VERSION.RELEASE}\n")
            w.write(
                "# ustawienia: cena=${settings.pricePerLiter} korekta=${settings.fuelFactor} " +
                    "prog_wznowienia_min=${settings.resumeMinutes}\n",
            )
            w.write("## TRASY (najnowsza pierwsza)\n${LogFormat.TRIPS_COLUMNS}\n")
            trips.forEach { w.write(LogFormat.tripRow(it) + "\n") }
            w.write("## JAZDA\n# kolumny: ${LogFormat.COLUMNS}\n")
            TripLog.copyTo(context, w)
            w.write("## DPF\n")
            w.write(DpfHub.logText(context))
            w.write("\n## SKAN STEROWNIKA\n")
            w.write(DidScanSession.lastResult(context))
        }
        return file
    }
}
