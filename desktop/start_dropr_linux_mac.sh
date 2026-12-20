#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
mkdir -p out
javac -encoding UTF-8 -d out QrCodeGenerator.java DroprMdns.java DroprProtocol.java DroprDesktopApp.java
exec java -cp out DroprDesktopApp "$@"
