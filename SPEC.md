# AA Trip: specyfikacja

## Cel
Prosta aplikacja na telefon z ekranem w Android Auto, która przez skaner OBD
rejestruje trasę (bez GPS) i liczy dystans, spalanie, zużyte paliwo i jego koszt.

## Sprzęt
| Element | Wartość |
|---|---|
| Telefon | Nothing Phone (1), Android 15 |
| Android Auto | bezprzewodowe |
| Skaner | Vgate iCar Pro, ELM327 v2.3, Bluetooth 4.0 (BLE) |
| Samochód | Skoda Octavia II (1Z5), 2013, 1.6 TDI CAYC, bez start-stop |

## Działanie
- W telefonie: przycisk „Connect” (połączenie ze skanerem) i ustawienia (cena za litr, próg wznowienia).
- W aucie: dashboard oraz przyciski Start i Zatrzymaj. Nagrywania z telefonu nie ma.
- Dashboard: dystans, spalanie aktualne, spalanie średnie, zużyte paliwo, koszt.
- Po zgaszeniu silnika (albo utracie skanera) trasa od razu widać w historii.
  O przerwie decydują dane z OBD, więc samo zerwanie Android Auto przy pracującym silniku nie przerywa trasy.
- Powrót w ciągu 15 minut (wartość do zmiany w ustawieniach) kontynuuje tę samą trasę.
- Ręczne „Zatrzymaj” zamyka trasę na stałe.
- Historia: data, czas, dystans, średnie spalanie, litry, koszt, cena za litr z dnia przejazdu.
- Bez eksportu.
- Ekran w aucie: najwyżej 3 wiersze, żeby nie trzeba było przewijać (odświeżanie cofa na górę).

## Technika
- Kotlin, Android for Cars App Library 1.7.0, kategoria IOT.
- Nagrywaniem zarządza usługa w telefonie, Android Auto jest ekranem i pilotem.
- Dane trasy zapisywane na bieżąco.
- Budowanie: GitHub Actions. Instalacja ze źródłem „Sklep Play”: KingInstaller z Shizuku (działa).

## Dane z samochodu (potwierdzone logami)
- Standardowe OBD, tryb 01, CAN 11 bit 500 kb/s. Brak PID 5E, 34, 44.
- Używane: 0C obroty, 0D prędkość, 10 przepływ powietrza (MAF), 24 lambda, 4F skala lambdy (32).
- Dystans: prędkość całkowana w czasie.
- Paliwo: l/h = MAF / (14,5 * lambda) * 3600 / 835. To szacunek.
- Lambda 0 (zimny start): w ruchu powietrze liczone proporcją z pomiarów tej trasy
  (zanim będzie ich dość: lambda 3,5). Chwilowe spalanie jest wtedy oznaczone znakiem ≈.
- Postój i toczenie poniżej 10 km/h: minimum zależne od obrotów, 0,60 l/h do 780 obr.,
  potem +0,15 l/h na każde 100 obr., najwyżej 0,95. Bez sondy na postoju liczone samo minimum.
  Dopasowane do obserwacji deski (listopad i grudzień 2026). Odcięcie paliwa zostaje zerem.
- Lambda na końcu skali: odcięcie paliwa, spalanie 0.
- Korekta spalania w ustawieniach, kalibrowana tankowaniami "do pełna".
- Silnik wyłączony: obroty 0 lub brak odpowiedzi przez 8 s.

## Dziennik jazdy (do strojenia algorytmu)
- Każdy odczyt z auta (3-4 na sekundę) trafia do pliku `jazda_log.csv`, także poza nagrywaniem trasy.
  Kolumny w `trip/LogFormat.kt`: surowe dane (obroty, prędkość, MAF, lambda), spalanie z sondy
  (`obd_lph`), szacunek bez sondy (`model_lph`), samo powietrze (`powietrze_lph`), wartość użyta
  (`uzyte_lph`), stan trasy oraz co 10 s temperatury, MAP, obciążenie, przepustnica, napięcie, olej, listwa.
- Zdarzenia w wierszach zaczynających się od `#`: start i stop trasy, zgaszenie silnika, utrata skanera,
  notatki z telefonu.
- Limit 8 MB, po przekroczeniu ginie starsza połowa. Ekran „Dziennik jazdy” w telefonie: notatka,
  udostępnienie, zapis w Pobranych, czyszczenie.
- Eksport składa jeden plik: trasy, dziennik jazdy i dziennik DPF.

## Korekta w jeździe
- Wynik z MAF i lambdy od 10 km/h mnożony przez 1,09 (jazda 13.12.2026: deska 7,0, aplikacja 6,42
  przy zgodnym postoju). Postój i minimum z obrotów bez korekty. Do zastąpienia ilością wtrysku.

## Skan sterownika (Diagnostyka)
- Faza 1: odczyt 22 dla 1000-2FFF i F400-F4FF pod 7E0 (sesja 1003, gdy domyślna nie wystarcza),
  zapis odpowiadających adresów. Faza 2: wartości 1-4 bajtowe czytane w kółko, kierowca na zmianę
  wolne obroty i ok. 2000 obr. według napisu na ekranie. Tylko na postoju; na koniec 1001.
- Wynik w `skan_sterownika.txt`, dołączany do eksportu dziennika.

## DPF (tylko odczyt)
- Widok w aucie przełączany przyciskiem „DPF”, powrót przyciskiem „Trasa”. Dwa ekrany zamiast
  zakładek, bo zmiana danych w zakładce nie liczy się jako odświeżenie.
- UDS 22 do adresu 7E0, co 5 s. Adresy i przeliczniki w `dpf/Dpf.kt`.
- Wypalanie: status 2087 różny od zera albo dotrysk 2/3 różny od zera; koniec po 60 s bez nich.
- Szacunek do następnego wypalania: tempo przybywania sadzy do progu 24 g.
- Dziennik DPF w telefonie do weryfikacji powyższych założeń.
- Bez wymuszania wypalania (zapis do sterownika), decyzja odłożona.

## Etapy
1. Aplikacja testowa w Android Auto. ZALICZONE.
2. Połączenie BLE, odczyt danych, log diagnostyczny. ZALICZONE.
3. Liczenie spalania, dashboard, historia, ustawienia. ZALICZONE 2026-11-29.
4. Widok DPF, minimum spalania z obrotów, dziennik jazdy.  <- TERAZ (test w aucie)

## Otwarte
- Wartość korekty spalania (porównanie z deską od tego samego momentu albo tankowania).
- Jak sterownik zgłasza wypalanie i czy sadza obliczona spada na bieżąco.
- Rzeczywisty próg rozpoczęcia wypalania.
