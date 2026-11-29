package pl.aatrip.dpf

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.util.Log
import pl.aatrip.trip.Format
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Wspólny stan DPF dla usługi i ekranów: powiadomienia o wypalaniu, punkt
 * odniesienia do szacunku i dziennik, z którego poznamy zachowanie auta.
 */
object DpfHub {
    private var monitor: DpfMonitor? = null
    private var lastLogged = 0L
    private var lastStatus: Double? = null

    @Synchronized
    fun <T> use(context: Context, block: (DpfMonitor) -> T): T =
        block(monitor ?: load(context).also { monitor = it })

    @Synchronized
    fun onReading(context: Context, reading: DpfReading) {
        use(context) { current ->
            val anchor = current.anchor
            val now = System.currentTimeMillis()
            val event = current.update(reading, now)
            if (current.anchor != anchor) saveAnchor(context, current.anchor)

            val status = reading[DpfValue.REGEN_STATUS]
            // Podczas wypalania i przy zmianach zapisujemy każdą rundę, inaczej co minutę.
            if (event != null || current.burning || reading.burning == true || status != lastStatus ||
                now - lastLogged >= 60_000
            ) {
                append(context, line(now, reading, current.burning))
                lastLogged = now
                lastStatus = status
            }
            if (event != null) announce(context, event)
        }
    }

    @Synchronized
    fun onEngineOff(context: Context) {
        use(context) { current ->
            val event = current.engineOff() ?: return@use
            append(context, "${time(System.currentTimeMillis())};silnik zgaszony w trakcie wypalania")
            announce(context, event)
        }
    }

    @Synchronized
    fun logText(context: Context): String {
        val file = logFile(context)
        return if (file.exists()) HEADER + "\n" + file.readText() else ""
    }

    private fun load(context: Context): DpfMonitor {
        val prefs = prefs(context)
        val distance = prefs.getString("distance", null)?.toDoubleOrNull()
        val soot = prefs.getString("soot", null)?.toDoubleOrNull()
        return DpfMonitor(if (distance != null && soot != null) DpfMonitor.Anchor(distance, soot) else null)
    }

    private fun saveAnchor(context: Context, anchor: DpfMonitor.Anchor?) {
        if (anchor == null) return
        prefs(context).edit()
            .putString("distance", anchor.distanceKm.toString())
            .putString("soot", anchor.sootGrams.toString())
            .apply()
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences("dpf", Context.MODE_PRIVATE)

    private fun line(now: Long, r: DpfReading, burning: Boolean): String {
        val values = DpfValue.entries.joinToString(";") { value ->
            r[value]?.let { Format.number(it, 2) }.orEmpty()
        }
        return "${time(now)};${if (burning) 1 else 0};$values"
    }

    private fun time(ms: Long) = SimpleDateFormat("dd.MM HH:mm:ss", Locale.ROOT).format(Date(ms))

    private fun logFile(context: Context) = File(context.applicationContext.filesDir, "dpf_log.csv")

    private fun append(context: Context, line: String) {
        try {
            val file = logFile(context)
            // Dziennik ma limit, żeby dało się go udostępnić jako tekst.
            if (file.length() > MAX_LOG_BYTES) {
                val lines = file.readLines()
                file.writeText(lines.drop(lines.size / 2).joinToString("\n") + "\n")
            }
            file.appendText(line + "\n")
        } catch (e: IOException) {
            Log.e("DpfHub", "Nie można zapisać dziennika DPF", e)
        }
    }

    private fun announce(context: Context, event: DpfMonitor.Event) {
        val text = when (event) {
            DpfMonitor.Event.STARTED -> "Rozpoczęło się wypalanie DPF. Nie gaś silnika."
            DpfMonitor.Event.ENDED -> "Wypalanie DPF zakończone."
            DpfMonitor.Event.INTERRUPTED -> "Silnik zgaszony w trakcie wypalania DPF."
        }
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel("dpf", "Wypalanie DPF", NotificationManager.IMPORTANCE_HIGH),
        )
        val notification = Notification.Builder(context, "dpf")
            .setSmallIcon(android.R.drawable.stat_sys_warning)
            .setContentTitle("AA Trip: DPF")
            .setContentText(text)
            .setAutoCancel(true)
            .build()
        manager.notify(2, notification)
    }

    private const val MAX_LOG_BYTES = 120_000L
    private const val HEADER = "czas;wypalanie;sadza_obl_g;sadza_zm_g;status;km_od;min_od;" +
        "temp_przed;temp_za;cisnienie_hPa;dotrysk2;dotrysk3"
}
