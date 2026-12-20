# Dropr – Specifikace (Kroky 1 až 5B)

Stav: **návrh podle zadání, zatím neimplementováno** (aktuálně se provádí pouze Krok 0).

## Rozsah
- Rychlé zasílání souborů a textů mezi zařízeními bez účtu, bez cloudu, bez reklam a sledování.
- Příjemce bez aplikace si může stáhnout soubor v prohlížeči přes QR (Krok 2).
- Odesílání primárně ze systémové nabídky Sdílet a přes spodní panel (`ShareReceiverActivity`, Krok 3 a 5B).
- Krátký cyklus: najít → potvrdit → přenést → odpojit. Bez trvalého běhání na pozadí.

## Mimo rozsah (zakázáno bez písemného souhlasu)
- BLE objevení a řazení podle síly signálu
- P2P přes internet (signální server, WebRTC, TURN)
- Paralelní proudy, streamované ZIP pro P2P
- Dropr Labs, PC, iOS, web, přenos obrazovky
- Nástěnka, hlavní obrazovka odesílání, historie odeslaného, pokročilé nastavení

## Obrazovky (3 záložky)
1. **Zařízení**: spárovaná zařízení, Auto-Accept, Zapomenout, Primární tlačítko „Přidat zařízení“.
2. **Přijato**: přijaté soubory od nejnovějšího (Dnes, Včera, datum), Otevřít, Zobrazit ve složce, hromadné smazání záznamu (ne souboru).
3. **Nastavení** (4 karty): kdo může posílat, složka ukládání (SAF), haptika, zásady a licence.

## Jednotlivé kroky
- **Krok 0**: struktura projektu a ověření buildu.
- **Krok 1**: téma, 3 prázdné záložky, identita (EC P-256 v Android Keystore + Dropr ID), DataStore, Zásady a licence, ikona.
- **Krok 2**: příjem v prohlížeči přes QR (Ktor CIO HTTP na IP Wi-Fi, jednorázový token, ZXing, ZIP za letu s limitem 4 GB).
- **Krok 3**: `ShareReceiverActivity`, spodní panel (kroky 1 a 2), zkratky `ShortcutManager`, přechod Dropr ID z `DRP-XXXX` na ID z klíče.
- **Krok 4**: offline hotspot (`LocalOnlyHotspot` + `WifiNetworkSpecifier`).
- **Krok 5A**: mDNS/NSD (`_dropr._tcp`), párování a přenos se vzájemným TLS, Room databáze, MediaStore/SAF ukládání.
- **Krok 5B**: plný spodní panel, oznámení, celoobrazovková žádost, Auto-Accept, Přijato, haptika.
