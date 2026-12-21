DROPR PRO WINDOWS 1.0.0 — NÁVOD K INSTALACI
===========================================

Tento balíček obsahuje moderní desktopovou aplikaci Dropr pro PC
(s barevnými animacemi, mTLS 1.3, QR párováním, animovaným uvítáním
a interaktivním tutoriálem) + vlastní animovaný instalátor.

1. RYCHLÁ INSTALACE NA WINDOWS (bez nutnosti kompilace)
   - Rozbal celý ZIP archiv.
   - Dvakrát klikni na: installer\Install-Dropr.bat
   - Otevře se animovaný průvodce instalací, zkopíruje se aplikace do
     %LOCALAPPDATA%\Programs\Dropr, vytvoří se zástupci na ploše
     a v nabídce Start a Dropr se rovnou spustí s uvítacím tutoriálem.

   (Pokud na PC ještě nemáš Node.js, nainstaluj ho příkazem:
    winget install OpenJS.NodeJS.LTS)

2. SESTAVENÍ NATIVNÍHO .EXE INSTALÁTORU (na Windows)
   - Otevři složku v terminálu a spusť:
     npm install
     npm run dist:win
   - Výsledný instalátor vznikne v: dist-installer\Dropr-Setup-1.0.0.exe

3. NÁHLED ANIMOVANÉHO INSTALÁTORU
   - Otevři installer\installer-wizard.html v libovolném prohlížeči.
