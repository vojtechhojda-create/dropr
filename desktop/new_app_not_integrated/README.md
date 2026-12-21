# Dropr pro Windows

Plně funkční moderní desktopová aplikace (Electron) pro offline přenos souborů a textů po místní Wi-Fi se šifrováním **mTLS 1.3** – bez účtu, cloudu a reklam. Je 100% kompatibilní s protokolem **Dropr Protocol v1** aplikace Dropr pro Android.

## Spuštění
```bash
npm install
npm start
```
Na Windows stačí dvojklik na `start.bat`.

## Testy
```bash
npm test
```

## Co je hotové
- **Identita a kryptografie (`src/main/x509.js`)**: vlastní EC P-256 klíč a X.509 certifikát, trvalé Dropr ID (Base32 ze SHA-256) a 6místný SAS kód pro párování.
- **Plný protokol Dropr v1 (`src/main/protocol.js`, `src/main/stream-codec.js`)**: vzájemné TLS 1.3 s připnutím SHA-256 otisku, 256 KB bloky, navazování přerušených přenosů (`.droprpart`), ověření kontrolního součtu SHA-256, posílání více souborů i textových poznámek a stahování Browser QR odkazů z telefonu.
- **Objevení v místní síti (`src/main/mdns.js`)**: automatický mDNS (RFC 6762) pro `_dropr._tcp.local.` včetně volitelného filtru místnosti Dropr Labs.
- **Skutečné QR kódy (`src/main/qr.js`)**: čistě JS ISO/IEC 18004 generátor (bez externích závislostí) pro párování (`dropr://pair?...`) i sdílení do prohlížeče.
- **Sdílení bez aplikace (`src/main/browser-share.js`)**: jednorázový HTTP odkaz v místní síti s platností 10 minut a automatickým zneplatněním po stažení.
- **Moderní UI v češtině (`src/renderer/`)**:
  - Přehled s dropzónou a stavem serveru
  - Spárovaná zařízení (online stav, odesílání souborů a textů, drag & drop přímo na položku, přejmenování, důvěra: důvěřovat / ptát se / blokovat, oznámení, odebrání)
  - Zařízení poblíž (živé mDNS, QR párování, ruční token)
  - Přidat zařízení (vlastní QR kód, vložení `dropr://pair`, `dropr://hs` nebo `http://` odkazu, ruční IP:port:token)
  - Sdílet přes QR (Browser Share server)
  - Přijaté soubory (trvalá historie, otevření souboru/složky, mazání)
  - Nastavení (identita PC, místnost, barva zvýraznění, velikost rozhraní, zaoblení, animace, sbalený panel, vždy navrchu, složka pro přijaté, oznámení, zvuk, chování při kolizi názvu, obnovení výchozího nastavení)
  - Plovoucí lišta aktivního přenosu s rychlostí a zrušením, modální potvrzení párování/příjmu/kolize a systémová oznámení.
