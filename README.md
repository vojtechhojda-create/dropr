# Dropr (Android)

Uzavřený software – Všechna práva vyhrazena.

Aplikace pro rychlý a bezpečný offline přenos souborů a textů mezi zařízeními bez účtu, bez cloudu, bez reklam a bez sledování.

## Implementováno
- **Identita & zabezpečení**: neexportovatelný pár klíčů EC P-256 v Android Keystore, Dropr ID (`base32(SHA-256(pubKey))`), `allowBackup="false"` a vyloučení databáze/klíčů/nastavení ze záloh.
- **Lokální P2P přenos**: mDNS/NSD (`_dropr._tcp`), párování přes QR nebo manuální údaje s ověřením 6místného kódu, vzájemné TLS 1.3 s připnutím otisku certifikátu, bloky 256 KB, kontrola SHA-256, ukládání do `Pictures/Dropr`, `Documents/Dropr`, `Downloads/Dropr` nebo SAF složky.
- **Příjem v prohlížeči přes QR**: čistý bez-závislostní Kotlin `ServerSocket` HTTP/1.1 server (bez Ktor `CallLogging` a bez SLF4J), vázaný jen na IP Wi-Fi, 128bit jednorázový token, streamovaný ZIP do 4 GB, `Cache-Control: no-store`, `Referrer-Policy: no-referrer`, automatické vypnutí po stažení / 10 min / ztrátě Wi-Fi.
- **Offline hotspot**: `LocalOnlyHotspot` + `WifiNetworkSpecifier` s 90s automatickým vypnutím a varováním o odpojení internetu.
- **Sdílecí nabídka a spodní panel**: transparentní `ShareReceiverActivity` (`ACTION_SEND`, `ACTION_SEND_MULTIPLE`), přímé cíle přes `ShortcutManager`, jediný `ModalBottomSheet` pro odesílání, příjem, odpočet 70 s, výsledek i dialog zrušení.
- **Integrace Androidu a oznámení**: krátkodobá `TransferForegroundService` (`connectedDevice`) jen po dobu aktivního přenosu nebo zapnuté viditelnosti, 3 kanály oznámení (příchozí s akcemi Přijmout/Odmítnout a FSI, aktivní s živým průběhem a Zrušit, dokončené s akcemi Otevřít/Zobrazit ve složce), `TransferActionReceiver` a dlaždice rychlých nastavení `DroprTileService`.
- **UI, značka a animace**: 3 záložky s plynulými přechody `AnimatedContent` (Zařízení s animovanou značkou „Orbitální podání ruky“ a pulzujícím majákem, Přijato s animací výběru a karet, Nastavení se 4 kartami), animovaný spodní panel přenosu (protiběžné skenování, živý prstenec průběhu, pružinový odznak výsledku), dynamické barvy se zálohou Brand Dark (`#111827`/`#1F2937`/`#22C55E`), fixní stavové barvy, haptika, biometrie pro neznámého odesílatele, lokalizace `cs` + `en`, čistě vektorová adaptivní i monochromatická ikona.

## Sestavení a testy
```bash
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest
./gradlew :app:lintDebug
```

## Co je neověřeno
- Spuštění na fyzickém zařízení (v tomto prostředí není emulátor ani ADB): oříznutí nové vektorové ikony v launcheru, plynulost animací na displeji, reálné mDNS/TLS/LocalOnlyHotspot mezi dvěma telefony, `TransferForegroundService` a `DroprTileService`, interaktivní akce oznámení a full-screen intent na zamčeném telefonu a testy kontrastu na 3 tapetách.
