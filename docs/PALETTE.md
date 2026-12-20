# Dropr – Paleta, kontrasty a ikona

## Záložní tmavé barvy (bez dynamických barev)
- Pozadí: `#111827`
- Karta: `#1F2937`
- Text: `#F9FAFB`
- Sekundární text: `#9CA3AF`
- Akcent: `#22C55E`
- Text na akcentu: `#052E16`

## Pevné stavové barvy (nikdy se neharmonizují)
- Připojeno: `#4ADE80`
- Čekání: `#FBBF24`
- Chyba (tmavý režim): `#F87171`
- Chyba (světlý režim): `#B91C1C`

## Měření WCAG kontrastu (vypočteno skriptem)
| Kombinace | Kontrast |
| --- | --- |
| `#F9FAFB` na `#111827` | 16.98:1 |
| `#F9FAFB` na `#1F2937` | 14.05:1 |
| `#9CA3AF` na `#1F2937` | 5.78:1 |
| `#052E16` na `#22C55E` | 6.54:1 |
| `#4ADE80` na `#1F2937` | 8.42:1 |
| `#FBBF24` na `#1F2937` | 8.79:1 |
| `#F87171` na `#1F2937` | 5.31:1 |
| `#FF0000` na `#1F2937` (reference) | 3.67:1 |
| `#B91C1C` na `#FFFFFF` | 6.47:1 |

## Test kontrastu na třech tapetách (světlá, tmavá, pestrá)
- Neověřeno na zařízení (v tomto běhovém prostředí není emulátor ani ADB).

## Ikona aplikace („Orbitální podání ruky“)
- Originální geometrický koncept bez tečky, šipky i klišé Wi-Fi routeru: dva soustředné páry protilehlých oblouků (`#22E07A` smaragd a `#E4FFF0` mátově bílá na `#060A08`) natočené pod úhlem s čistými 30° průchody. Symbolizuje dvě zařízení obrácená přímo k sobě při šifrované P2P výměně.
- Soubory: čisté vektorové zdroje `ic_launcher_foreground.xml` (108×108, bezpečná zóna 66 dp), `ic_launcher_monochrome.xml` (Android 13+ tematická ikona), `ic_dropr_waves.xml` (24 dp pro oznámení a dlaždici rychlých nastavení), `ic_launcher_background.xml`, `mipmap-anydpi-v26/ic_launcher*.xml`, supersamplované `mipmap-*/ic_launcher*.png`, `branding/dropr-icon.svg`, `store/dropr-icon-512.png`.
- Animovaná značka v UI: `DroprBrandMark` (režimy `IDLE`, `BREATHE`, `BEACON`, `SCANNING`, `TRANSFERRING`) a `AnimatedOutcomeBadge` pro výsledky přenosu.
- Ověření oříznutí na zařízení: neověřeno.
