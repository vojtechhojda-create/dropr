package com.example.core.labs

/**
 * Standard Wi-Fi QR code payload formatter (ZXing / Android Camera / iOS Camera compatible).
 * Produces `WIFI:T:<auth>;S:<ssid>;P:<pass>;H:<hidden>;;` with proper backslash escaping.
 */
enum class WifiSecurityType(val qrValue: String, val label: String) {
    WPA("WPA", "WPA/WPA2/WPA3"),
    WEP("WEP", "WEP"),
    OPEN("nopass", "Open"),
}

object WifiQrFormatter {
    fun escape(raw: String): String = buildString(raw.length) {
        for (ch in raw) {
            if (ch == '\\' || ch == ';' || ch == ',' || ch == ':' || ch == '"') {
                append('\\')
            }
            append(ch)
        }
    }

    fun format(
        ssid: String,
        password: String,
        security: WifiSecurityType,
        hidden: Boolean = false,
    ): String {
        val cleanSsid = ssid.trim()
        if (cleanSsid.isEmpty()) return ""
        val sb = StringBuilder("WIFI:T:")
        sb.append(security.qrValue)
        sb.append(";S:").append(escape(cleanSsid))
        if (security != WifiSecurityType.OPEN) {
            sb.append(";P:").append(escape(password))
        }
        if (hidden) {
            sb.append(";H:true")
        }
        sb.append(";;")
        return sb.toString()
    }
}
