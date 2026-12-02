package pl.aatrip.trip

import android.content.Context
import android.os.SystemClock
import android.util.Log
import java.io.File
import java.io.IOException
import java.io.Writer

/**
 * Dziennik jazdy w pliku: każdy odczyt z auta i zdarzenia (start, zgaszenie silnika, błędy).
 * Służy do strojenia algorytmu na prawdziwych danych. Zapis jest buforowany i dopisywany
 * co kilka sekund, a plik ma limit rozmiaru, po którego przekroczeniu ginie starsza połowa.
 */
object TripLog {
    private const val FILE_NAME = "jazda_log.csv"
    private const val FLUSH_MS = 5000L
    private const val MAX_BYTES = 8L * 1024 * 1024

    private val buffer = StringBuilder()
    private var lastFlush = 0L

    @Synchronized
    fun add(context: Context, line: String) {
        buffer.append(line).append('\n')
        if (SystemClock.elapsedRealtime() - lastFlush >= FLUSH_MS) flush(context)
    }

    /** Wiersz zaczynający się od # to zdarzenie albo notatka, nie odczyt. */
    @Synchronized
    fun event(context: Context, text: String) {
        buffer.append("# ").append(LogFormat.stamp(System.currentTimeMillis())).append(' ')
            .append(text.replace('\n', ' ')).append('\n')
        flush(context)
    }

    @Synchronized
    fun flush(context: Context) {
        lastFlush = SystemClock.elapsedRealtime()
        if (buffer.isEmpty()) return
        val file = file(context)
        try {
            file.appendText(buffer.toString())
            if (file.length() > MAX_BYTES) dropOlderHalf(file)
        } catch (e: IOException) {
            Log.e("TripLog", "Nie można zapisać dziennika jazdy", e)
        }
        buffer.setLength(0)
    }

    @Synchronized
    fun sizeBytes(context: Context): Long {
        flush(context)
        return file(context).takeIf { it.exists() }?.length() ?: 0L
    }

    @Synchronized
    fun clear(context: Context) {
        buffer.setLength(0)
        file(context).delete()
    }

    /** Kopiuje cały dziennik do [out]. */
    @Synchronized
    fun copyTo(context: Context, out: Writer) {
        flush(context)
        val file = file(context)
        if (file.exists()) file.reader(Charsets.UTF_8).use { it.copyTo(out) }
    }

    private fun file(context: Context) = File(context.applicationContext.filesDir, FILE_NAME)

    private fun dropOlderHalf(file: File) {
        val bytes = file.readBytes()
        var cut = bytes.size / 2
        while (cut < bytes.size && bytes[cut] != '\n'.code.toByte()) cut++
        file.writeBytes(bytes.copyOfRange(minOf(cut + 1, bytes.size), bytes.size))
    }
}
