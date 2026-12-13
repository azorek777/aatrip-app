package pl.aatrip.obd

/**
 * Czysta logika skanu sterownika: zakres adresów, odczyt odpowiedzi UDS 22
 * i plan kroków z poleceniami dla kierowcy.
 */
object DidScan {

    /** Zakresy przeszukiwane w pierwszej fazie. Tu leżą m.in. dane DPF (208B, 297B). */
    val RANGES: List<IntRange> = listOf(0x1000..0x2FFF, 0xF400..0xF4FF)

    val total: Int = RANGES.sumOf { it.last - it.first + 1 }

    fun command(did: Int): String = "22" + hex4(did)

    fun hex4(value: Int) = value.toString(16).uppercase().padStart(4, '0')

    /**
     * Dane z pozytywnej odpowiedzi (bajty po 62 XX XX) jako tekst szesnastkowy,
     * albo null. Obsługuje też odpowiedzi wieloramkowe ELM327 ("0: 62 ...").
     */
    fun data(response: String?, did: Int): String? {
        if (response == null) return null
        val lines = response.split('\r', '\n').map { it.trim() }.filter { it.isNotEmpty() }
        val joined = StringBuilder()
        for (line in lines) {
            var text = line.filterNot { it == ' ' }.uppercase()
            // Numer ramki "0:", "1:" ... przed danymi.
            val colon = text.indexOf(':')
            if (colon in 1..2) text = text.substring(colon + 1)
            // Sama długość odpowiedzi wieloramkowej, np. "00A".
            if (text.length == 3 && lines.size > 1) continue
            if (text.all { it in HEX }) joined.append(text)
        }
        val marker = "62" + hex4(did)
        val at = joined.indexOf(marker)
        if (at < 0) return null
        val rest = joined.substring(at + marker.length)
        return if (rest.isEmpty() || rest.length % 2 != 0) null else rest
    }

    /** Kod odmowy (np. "31" brak adresu, "7F" zła sesja) albo null. */
    fun refusal(response: String?): String? {
        val text = response?.filterNot { it == ' ' || it == '\r' || it == '\n' }?.uppercase() ?: return null
        val at = text.indexOf("7F22")
        return if (at >= 0 && text.length >= at + 6) text.substring(at + 4, at + 6) else null
    }

    /** Krok drugiej fazy: co ma robić kierowca i jak długo. */
    class Step(val code: String, val instruction: String, val seconds: Int)

    /** Plan drugiej fazy; [roundSeconds] to czas jednego przejścia przez wszystkie adresy. */
    fun plan(roundSeconds: Int): List<Step> {
        // Każdy krok trwa co najmniej dwa pełne przejścia, żeby każdy adres był odczytany dwa razy.
        val hold = maxOf(30, roundSeconds * 2 + 5)
        return listOf(
            Step("JALOWY", "Nie dotykaj gazu, silnik na wolnych obrotach.", hold),
            Step("GAZ", "Wciśnij gaz i trzymaj ok. 2000 obr./min.", hold),
            Step("JALOWY", "Puść gaz, wolne obroty.", hold),
            Step("GAZ", "Znowu ok. 2000 obr./min i trzymaj.", hold),
            Step("JALOWY", "Puść gaz, za chwilę koniec.", maxOf(20, roundSeconds + 5)),
        )
    }

    private const val HEX = "0123456789ABCDEF"
}
