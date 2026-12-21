; Vlastní NSIS úpravy pro Dropr Setup (čeština + pravidlo pro místní Wi-Fi mDNS)
!macro customInstall
  DetailPrint "Nastavuji zástupce a privátní Wi-Fi pro Dropr..."
  nsExec::ExecToLog 'netsh advfirewall firewall add rule name="Dropr mDNS (Private)" dir=in action=allow protocol=UDP localport=5353 profile=private'
!macroend

!macro customUnInstall
  DetailPrint "Odstraňuji pravidla sítě Dropr..."
  nsExec::ExecToLog 'netsh advfirewall firewall delete rule name="Dropr mDNS (Private)"'
!macroend
