# Dropr Desktop (PC companion)

Lehká multiplatformní PC aplikace (**Windows / macOS / Linux**) bez účtu, cloudu a externích knihoven, která mluví stejným šifrovaným protokolem **TLS 1.3 mTLS** jako Android aplikace Dropr.

## Požadavky
- **JDK 17 nebo novější** (např. Eclipse Temurin JDK).

## Spuštění
- **Windows:** poklepej na `start_dropr_windows.bat`
- **macOS / Linux:** `chmod +x start_dropr_linux_mac.sh && ./start_dropr_linux_mac.sh`
- **Terminál (bez GUI):** přidej parametr `--cli`

## Co umí
- **Moderní rozhraní s levým panelem**: přehledná navigace (*Zařízení*, *QR & Propojení*, *Přijato*, *Nastavení*) a podpora přetahování souborů (Drag & Drop).
- **Vestavěný generátor QR kódů**: zobrazuje párovací QR kód pro okamžité naskenování telefonem i vlastní QR kódy pro libovolný odkaz nebo text (včetně uložení do PNG).
- **Snadné propojení (mDNS `_dropr._tcp`)**: automatické vyhledávání a zobrazení zařízení Dropr v místní Wi-Fi síti.
- **Šifrované párování (mTLS 1.3 + 6místný kód)** pomocí `dropr://pair?...` odkazu (oběma směry mezi PC a telefonem).
- **Přenos souborů po 256 KB blocích** s ověřením SHA-256 a navázáním přerušených souborů (`.droprpart`).
- **Automatické ukládání** přijatých souborů přímo do `~/Downloads/Dropr` (složku lze změnit v *Nastavení*).
- **Stahování Browser QR odkazů** z telefonu (vlož `http://...` odkaz na kartě *QR & Propojení*).

## Vytvoření nativního instalátoru (volitelně)
Na svém PC s JDK 17+ můžeš zabalit vlastní `.exe` / `.msi` / `.dmg` / `.deb`:

```bash
mkdir -p out dist
javac -encoding UTF-8 -d out QrCodeGenerator.java DroprMdns.java DroprProtocol.java DroprDesktopApp.java
jar --create --file dist/dropr-desktop.jar --main-class DroprDesktopApp -C out .
jpackage --input dist --name DroprDesktop --main-jar dropr-desktop.jar --main-class DroprDesktopApp
```
