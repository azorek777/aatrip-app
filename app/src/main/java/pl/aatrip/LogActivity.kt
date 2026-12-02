package pl.aatrip

import android.app.Activity
import android.content.ClipData
import android.content.ContentValues
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import pl.aatrip.trip.LogExport
import pl.aatrip.trip.TripLog
import java.io.File

/** Dziennik jazdy: notatki, wysyłanie, zapis w Pobranych i czyszczenie. */
class LogActivity : Activity() {

    private lateinit var info: TextView
    private lateinit var note: EditText
    private lateinit var clearButton: Button
    private var confirmClear = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = column()
        label(root, "Dziennik jazdy", 26f)
        info = label(root)
        label(
            root,
            "Dziennik zapisuje się sam, gdy silnik pracuje i skaner jest połączony. " +
                "Wyczyść go przed testem, a po teście wyślij mi plik.",
        )

        note = EditText(this).apply { hint = "Notatka, np. deska: 0,9 l/h na postoju" }
        root.addView(note)
        button(root, "Dodaj notatkę do dziennika") { addNote() }
        button(root, "Udostępnij dziennik") { export { share(it) } }
        button(root, "Zapisz w Pobranych") { export { saveToDownloads(it) } }
        clearButton = button(root, "Wyczyść dziennik jazdy") { clear() }
    }

    override fun onResume() {
        super.onResume()
        showSize()
    }

    private fun showSize() {
        val kb = TripLog.sizeBytes(this) / 1024
        info.text = "Rozmiar dziennika jazdy: $kb KB (limit 8192 KB)"
    }

    private fun addNote() {
        val text = note.text.toString().trim()
        if (text.isEmpty()) return
        TripLog.event(this, "NOTATKA: $text")
        note.setText("")
        Toast.makeText(this, "Dodano notatkę", Toast.LENGTH_SHORT).show()
    }

    private fun clear() {
        if (!confirmClear) {
            confirmClear = true
            clearButton.text = "Na pewno? Naciśnij jeszcze raz"
            return
        }
        confirmClear = false
        clearButton.text = "Wyczyść dziennik jazdy"
        TripLog.clear(this)
        showSize()
    }

    /** Składanie pliku trwa chwilę, więc poza głównym wątkiem. */
    private fun export(then: (File) -> Unit) {
        Toast.makeText(this, "Przygotowuję plik…", Toast.LENGTH_SHORT).show()
        Thread {
            try {
                val file = LogExport.build(this)
                runOnUiThread { then(file) }
            } catch (e: Exception) {
                runOnUiThread {
                    Toast.makeText(this, "Nie udało się: $e", Toast.LENGTH_LONG).show()
                }
            }
        }.start()
    }

    private fun share(file: File) {
        val uri = Uri.parse("content://$packageName.logs/${file.name}")
        val send = Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .putExtra(Intent.EXTRA_SUBJECT, "AA Trip: dziennik")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = ClipData.newRawUri(file.name, uri)
        startActivity(Intent.createChooser(send, "Udostępnij dziennik"))
        showSize()
    }

    private fun saveToDownloads(file: File) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            Toast.makeText(this, "Zapis w Pobranych wymaga Androida 10 lub nowszego.", Toast.LENGTH_LONG).show()
            return
        }
        try {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, file.name)
                put(MediaStore.Downloads.MIME_TYPE, "text/plain")
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            }
            val target = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("brak miejsca zapisu")
            contentResolver.openOutputStream(target)?.use { out -> file.inputStream().use { it.copyTo(out) } }
            Toast.makeText(this, "Zapisano w Pobranych: ${file.name}", Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Nie udało się zapisać: $e", Toast.LENGTH_LONG).show()
        }
    }
}
