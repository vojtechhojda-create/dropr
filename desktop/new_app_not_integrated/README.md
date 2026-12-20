# Dropr pro Windows

Základ aplikace (Electron). Zatím jen levý panel a nastavení.

```
npm install
npm start
```
Na Windows stačí dvojklik na `start.bat`.

## Ikona
Změníš ji v `src/renderer/icon.svg` – použije se v levém panelu i jako ikona okna na hlavním panelu Windows.
(Pro instalátor `.exe` bude později potřeba ještě `.ico`.)

## Nastavení
- **Vzhled:** barva zvýraznění, velikost rozhraní, zaoblení rohů, animace, sbalený panel a jeho šířka
- **Okno:** stále navrchu
- **Přenosy:** složka pro přijaté soubory, oznámení, zvuk, chování při stejném názvu (volby se zatím jen ukládají)
- **Obnovit výchozí nastavení** dole v sekci O aplikaci

Nastavení se ukládá v UI (`localStorage`); přidání další volby = řádek v `index.html`
s `data-setting="klíč"`, výchozí hodnota a případný efekt v `js/settings.js`.

## Panel
- tažení za pravý okraj mění šířku (dvojklik = výchozí), `Ctrl+B` sbalí do ikon
- zařízení v panelu otevře jeho stránku (přejmenování kliknutím na název, důvěra, volby)
- `Ctrl+,` otevře a zavře nastavení, `Esc` zavře aktuální stránku
- šířka panelu, stav sbalení a nastavení se pamatují (stejně jako velikost okna)

## Struktura
- `src/main/` – hlavní proces (okno, ikona, pamatování velikosti, bezpečnost)
- `src/preload/` – bezpečný most do UI
- `src/renderer/` – UI: `icon.svg`, `styles/` (barvy a rozměry v `tokens.css`), `js/`
