# Architektura navazujících projektů (Kroky 6, 12 a 13)

Tento repozitář je čistá Android aplikace (**Dropr**). Níže jsou přesné kontrakty pro externí backend a samostatné platformy mimo Android APK.

## Krok 6 — P2P přes Dropr ID (signální server + WebRTC/TURN)
- Kontrakt zpráv je v aplikaci implementován v `core/p2p/SignalingProtocol.kt`.
- Požadavky na nasazení externího serveru:
  - Stateless WebSocket server, mapu `droprId → socket` drží výhradně v RAM (bez databáze a bez ukládání souborů).
  - Limit velikosti zprávy: `64 KB`.
  - Nepřidávat CallLogging ani logování IP/ID/SDP.
  - TURN server jako záloha pro symetrický NAT (krátkodobé HMAC přihlašovací údaje).
  - Po nasazení předat `wss://` URL přes `SignalingConfig` (žádný pevný server není napevno v kódu).

## Krok 12 — Samostatná PC aplikace (Windows / Linux / macOS)
- PC rozvržení s levým barem zařízení a tlačítkem **Nastavení** dole bylo z Android aplikace odstraněno podle zadání a patří výhradně do samostatného desktopového projektu.
- Doporučený protokol: `DroprProtocol v1` (viz `docs/PROTOCOL.md`).
- Otevřená rozhodnutí před založením PC projektu:
  1. První cílová platforma (Windows vs Linux vs macOS).
  2. Technologie (Compose Multiplatform / Kotlin JVM vs Tauri + Rust).
  3. Samostatná aplikace vs rozšíření ProxyLinku (Krok 11).

## Krok 13 — iOS, macOS a webová verze
- Mimo rozsah Android repozitáře.
- Sdílené QR formáty a `DroprProtocol v1` umožní budoucí vzájemnou kompatibilitu bez změny Android klienta.
