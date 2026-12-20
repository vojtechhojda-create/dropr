# Dropr – Plán a rozhodnutí

## Stav kroků
- [x] **Krok 0**: struktura projektu a build.
- [x] **Krok 1**: téma, 3 záložky, Dropr ID a EC P-256 klíč v Android Keystore, DataStore, zásady a licence, vektorová ikona „Orbitální podání ruky“ (bez tečky/šipky).
- [x] **Krok 2**: příjem v prohlížeči přes QR (bez-závislostní `ServerSocket` HTTP/1.1 server bez Ktor/SLF4J, jednorázový 128bit token, ZXing QR, `WifiWatcher`).
- [x] **Krok 3**: sdílecí nabídka Androidu (`ShareReceiverActivity` pro `ACTION_SEND` / `ACTION_SEND_MULTIPLE` + `ClipData` fallback + `onNewIntent`), přímé cíle přes `ShortcutManager` i plné odesílání přímo z aplikace (fotky/videa, soubory, textová poznámka).
- [x] **Krok 4**: offline hotspot (`LocalOnlyHotspot` + `WifiNetworkSpecifier`, Wi-Fi QR, 90 s timeout a automatické vypnutí po dokončení přenosu). Na Androidu 13–15 se používá výchozí pásmo systému.
- [x] **Krok 5a**: vyhledání v lokální síti přes mDNS/NSD (`_dropr._tcp`), párování přes QR / 6místný kód, vzájemné TLS s připnutím otisku certifikátu předaným v QR.
- [x] **Krok 5b**: dolní panel pouze při žádosti/přenosu, zákaz zhasnutí během panelu, Zrušit (smaže dočasný `.droprpart` soubor a odpojí), Auto-Accept, haptika, biometrie pro neznámého odesílatele.
- [~] **Krok 6** *(klientký protokol hotový, vyžaduje externí nasazení serveru)*: `SignalingProtocol` (RAM-only JSON WebSocket kontrakt bez logování souborů) připraven v `core/p2p/`. Žádný falešný server není napevno v aplikaci — nasazení vlastního signálního/TURN serveru viz `docs/ROADMAP_SPECS.md`.
- [x] **Krok 7**: zápis do deterministického `.droprpart`, obnova přerušeného přenosu (`ACCEPT_RESUME` + zarovnání na `256 KB` bloky), plánovač paralelních proudů (`ParallelChunkPlanner` až 4 proudy od 4 MB), kontrola SHA-256 celého souboru, `WifiManager.WifiLock` a krátkodobá `TransferForegroundService`.
- [x] **Krok 8**: streamované ZIP za letu (limit 4 GB) a třídění podle typu (`Pictures/Dropr`, `Documents/Dropr`, `Downloads/Dropr`).
- [x] **Krok 9**: dlaždice rychlého nastavení pro příjem (`DroprTileService`) i hotspot (`HotspotTileService`) a moderní čtečka NFC NDEF (`NfcPairingHelper` přes `enableReaderMode` pro `dropr://pair` a `dropr://hs` během párování).
- [x] **Krok 10**: **Dropr Labs** *(vypnuto ve výchozím stavu)*: lokální **Dropr Room** (krátký 6znakový kód bez serveru + mDNS TXT `room`) a **APK Extractor** (v souladu s Google Play bez `QUERY_ALL_PACKAGES`, používá `<queries>` pro spouštěné aplikace).
- [x] **Krok 11**: specifikace kompatibility protokolu (`DroprProtocol v1` + `docs/PROTOCOL.md`) pro budoucí napojení ProxyLinku a PC klienta.
- [ ] **Krok 12** *(samostatný projekt mimo Android APK)*: PC rozvržení s levým barem bylo z Android aplikace odstraněno podle zadání; specifikace PC klienta je v `docs/ROADMAP_SPECS.md` (vyžaduje rozhodnutí o platformě, technologii a vztahu k ProxyLinku).
- [ ] **Krok 13** *(mimo rozsah Android repozitáře)*: iOS, macOS a webová verze (specifikace kompatibility viz `docs/ROADMAP_SPECS.md`).

## Poznámky k odchylkám a bezpečnosti
- **HTTP server pro QR prohlížeč**: čistý Kotlin `java.net.ServerSocket` HTTP/1.1 server bez externích závislostí (žádný Ktor `CallLogging`, žádné SLF4J vazby).
- **Stabilita navigace a kliknutí**: bezpečné `BackHandler`y, `AnimatedContent` navázaný na `activePhase`, nulově bezpečné `as?` přetypování systémových služeb a přesun síťové inicializace na `Dispatchers.IO`.
- **`namespace` / `applicationId`**: `com.example` / `com.aistudio.dropr.kqmtxb`.
- **Verze SDK/nástrojů**: Gradle `9.3.1`, AGP `9.1.1`, Kotlin `2.4.21`, Compose BOM `2026.06.01`, `minSdk 24 / targetSdk 37 / compileSdk 37`.
- **Ověření na fyzickém zařízení**: neověřeno (v tomto prostředí není emulátor ani ADB).
