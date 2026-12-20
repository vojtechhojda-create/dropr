# Dropr Protocol v1 — Specifikace pro Android, ProxyLink a PC

Tento dokument definuje jednotný síťový a párovací kontrakt (Krok 11), aby mohly samostatné aplikace (**Dropr Android**, **Dropr PC**, případně **ProxyLink**) sdílet stejný protokol a identitu zařízení.

## 1. Objevení v lokální síti (mDNS/NSD)
- Typ služby: `_dropr._tcp.`
- TXT záznamy (bez citlivých údajů):
  - `v`: verze protokolu (`1`)
  - `id`: zkrácené Dropr ID
  - `name`: zobrazovaný název zařízení (max 32 znaků)
  - `caps`: volitelný seznam schopností oddělený čárkou (`parallel,resume,room,single,zip`)
  - `room`: volitelný normalizovaný kód místnosti Dropr Labs (`XXXXXX`)

## 2. Identita a zabezpečení
- Dlouhodobý klíč: EC P-256 (Android Keystore / nativní OS keystore na PC).
- Transport: vzájemné TLS 1.3 (`needClientAuth = true`) s připnutím SHA-256 otisku certifikátu.
- Jednorázové párování: ověření 6místného SAS kódu odvozeného z obou veřejných klíčů a jednorázového tokenu.
- Zákaz logování tokenů, URL cest, IP adres, názvů souborů, klíčů a hesel.

## 3. Rámcování zpráv (DataInputStream/DataOutputStream UTF + binární proud)
- `PAIR` → výměna `droprId`, `name`, `token` → `ACCEPT` / `DECLINE`.
- `OFFER` → `fileName`, `mimeType`, `totalBytes`, `sha256Hex`:
  - Odpověď `DECLINE` — zamítnuto.
  - Odpověď `ACCEPT` — přenos od offsetu `0`.
  - Odpověď `ACCEPT_RESUME` + `Long resumeOffset` — obnovení přerušeného přenosu z `.droprpart` (zarovnáno na násobek `256 KB`).
- Binární proud po `256 KB` blocích (`output.flush()` před čekáním na potvrzení).
- Po kompletním uložení a kontrole SHA-256: `DONE`, jinak `FAIL` a smazání dočasného `.droprpart`.

## 4. QR formáty
- Párování: `dropr://pair?id=...&name=...&tok=...&host=...&port=...`
- Offline hotspot: `dropr://hs?s=...&p=...&port=...&fp=...&tok=...`
- Prohlížeč (bez aplikace): `http://<wifi-ip>:<port>/<128bit-hex-token>` (jednorázový odkaz, vyprší po 10 min; více souborů jako streamované ZIP do 4 GB).
