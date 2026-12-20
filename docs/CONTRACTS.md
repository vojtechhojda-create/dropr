# Dropr – Technické kontrakty

Stav: **návrh pro kroky 1 až 5B** (v Kroku 0 neexistuje žádná síťová ani kryptografická implementace).

## Logování (platí od prvního řádku kódu)
- Nikdy nelogovat: tokeny, cesty URL, HTTP hlavičky, IP adresy, názvy souborů, klíče ani hesla.
- Nepoužívat Ktor `CallLogging` ani SLF4J vazby.

## Identita a zálohy (od Kroku 1)
- Pár klíčů EC P-256 v Android Keystore (privátní klíč se neexportuje).
- `android:allowBackup="false"` a pravidla v `data_extraction_rules.xml` vyloučí ID, klíče a databázi.

## Token pro prohlížeč (od Kroku 2)
- 128 bitů ze `SecureRandom`, v cestě URL, jednorázový.
- Hlavičky: `Cache-Control: no-store`, `Referrer-Policy: no-referrer`.

## Párování a P2P přenos (od Kroku 5A)
- mDNS/NSD služba `_dropr._tcp` (TXT: verze protokolu, zkrácené Dropr ID, jméno).
- Vzájemné TLS s připnutým otiskem veřejného klíče protějšku.
- Přenos po blocích 256 KB s ověřením SHA-256 celého souboru.
- 6místný párovací kód odvozený z SHA-256 nad oběma veřejnými klíči a tokenem.
