package com.oscar.endulink.bike

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Datos contenidos en el código QR de la pantalla EasyConn de la moto (ej. Rieju Aventura 500, CFMoto, Voge, etc.):
 * `http://www.carbit.com.cn/down6/...?modelid=37512&sn=XXXX&action=9&ssid=DIRECT-HJ-5G-XXXXXX&pwd=xxxxxxxx&auth=WPA-PSK&name=HJ-5G-XXXXXX`
 * También soporta códigos estándar `WIFI:T:WPA;S:...;P:...;;`, JSON de emparejamiento y códigos `HJ-XXXXXX` / `DIRECT-...`.
 */
@Serializable
data class BikeQr(
    val name: String,
    val ssid: String,
    val password: String,
    val model: String,
    val serial: String
) {
    val hasValidWpaPassword: Boolean
        get() = password.isEmpty() || password.length in 8..63 ||
            (password.length == 64 && password.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' })

    companion object {
        /**
         * Detecta si el texto escaneado corresponde al QR secundario de «Descargar App» que muchas
         * pantallas TFT muestran junto al QR de conexión Wi-Fi (sin parámetros SSID/clave).
         */
        fun isAppDownloadOnlyQr(text: String): Boolean {
            val trimmed = text.trim()
            if (trimmed.isEmpty() || parse(trimmed) != null) return false
            val lower = trimmed.lowercase()
            return lower.startsWith("http://") || lower.startsWith("https://")
        }

        fun parse(text: String): BikeQr? {
            val trimmed = text.trim().trim('\uFEFF')
            if (trimmed.isEmpty()) return null

            if (trimmed.startsWith("WIFI:", ignoreCase = true)) {
                return parseStandardWifiQr(trimmed)
            }

            if (trimmed.startsWith("{") && trimmed.endsWith("}")) {
                parseJsonQr(trimmed)?.let { return it }
            }

            val qIndex = trimmed.indexOf('?')
            val hashIndex = trimmed.indexOf('#')
            val segments = mutableListOf<String>()
            if (qIndex != -1) {
                if (hashIndex > qIndex) {
                    segments.add(trimmed.substring(qIndex + 1, hashIndex))
                    val frag = trimmed.substring(hashIndex + 1).removePrefix("?")
                    if (frag.contains('=')) segments.add(frag)
                } else {
                    segments.add(trimmed.substring(qIndex + 1))
                }
            } else if (hashIndex != -1 && trimmed.indexOf('=', hashIndex) != -1) {
                segments.add(trimmed.substring(hashIndex + 1).removePrefix("?"))
            }

            if (segments.isEmpty()) {
                return parseAccountOrSsidCode(trimmed)
            }

            val fields = mutableMapOf<String, String>()
            for (segment in segments) {
                if (segment.isEmpty()) continue
                for (pair in segment.split("&")) {
                    val parts = pair.split("=", limit = 2)
                    if (parts.isEmpty() || parts[0].isEmpty()) continue
                    val key = decodeUrlComponent(parts[0].trim()).lowercase()
                    val rawVal = if (parts.size > 1) parts[1] else ""
                    val decoded = decodeUrlComponent(rawVal.replace("+", " "))
                    if (key.isNotEmpty() && !fields.containsKey(key)) {
                        fields[key] = decoded
                    }
                }
            }

            return buildFromFieldMap(fields)
        }

        private fun parseJsonQr(rawJson: String): BikeQr? {
            return try {
                val obj = Json.parseToJsonElement(rawJson).jsonObject
                val fields = mutableMapOf<String, String>()
                for ((k, v) in obj) {
                    val str = runCatching { v.jsonPrimitive.contentOrNull }.getOrNull()
                    if (str != null) {
                        fields[k.trim().lowercase()] = str
                    }
                }
                buildFromFieldMap(fields)
            } catch (_: Exception) {
                null
            }
        }

        private fun buildFromFieldMap(fields: Map<String, String>): BikeQr? {
            val ssidRaw = firstNonBlank(
                fields["ssid"],
                fields["wifissid"],
                fields["wifi_ssid"],
                fields["wifiname"],
                fields["wifi_name"],
                fields["ap_ssid"],
                fields["apname"]
            ).trim('"')

            val nameRaw = firstNonBlank(
                fields["name"],
                fields["devname"],
                fields["devicename"],
                fields["device_name"],
                fields["btname"],
                fields["blename"]
            ).trim('"')

            val resolvedName = when {
                nameRaw.isNotEmpty() -> nameRaw
                ssidRaw.startsWith("DIRECT-", ignoreCase = true) -> ssidRaw.substring(7)
                else -> ssidRaw
            }

            if (resolvedName.isEmpty()) return null
            val resolvedSsid = when {
                ssidRaw.isNotEmpty() -> ssidRaw
                resolvedName.startsWith("HJ-", ignoreCase = true) &&
                    !resolvedName.startsWith("HJ-5G-", ignoreCase = true) ->
                    "DIRECT-HJ-5G-${resolvedName.substring(3)}"
                else -> "DIRECT-$resolvedName"
            }

            val rawPassword = (
                fields["pwd"]
                    ?: fields["password"]
                    ?: fields["pw"]
                    ?: fields["pass"]
                    ?: fields["wifipwd"]
                    ?: fields["wifi_pwd"]
                    ?: fields["psk"]
                    ?: fields["key"]
                ).orEmpty().trim()
            val authMode = (fields["auth"] ?: fields["security"] ?: fields["enc"])
                ?.trim()
                ?.uppercase()
                .orEmpty()
            val isOpenAuth = authMode == "OPEN" || authMode == "NONE" || authMode == "NOPASS"
            val resolvedPassword = if (rawPassword.isEmpty() && !isOpenAuth) {
                "12345678"
            } else {
                rawPassword
            }

            return BikeQr(
                name = resolvedName,
                ssid = resolvedSsid,
                password = resolvedPassword,
                model = firstNonBlank(fields["modelid"], fields["model"], fields["channel"]),
                serial = firstNonBlank(fields["sn"], fields["serial"], fields["uuid"])
            )
        }

        private fun firstNonBlank(vararg values: String?): String {
            for (v in values) {
                val t = v?.trim()
                if (!t.isNullOrEmpty()) return t
            }
            return ""
        }

        private fun parseAccountOrSsidCode(input: String): BikeQr? {
            val rawTrimmed = input.trim().trim('"')
            if (rawTrimmed.startsWith("DIRECT-", ignoreCase = true)) {
                val suffix = rawTrimmed.substring(7).trim()
                if (suffix.isEmpty()) return null
                // Preservar mayúsculas/minúsculas exactas del SSID (802.11 distingue capitalización)
                val exactSsid = "DIRECT-$suffix"
                return BikeQr(
                    name = suffix,
                    ssid = exactSsid,
                    password = "12345678",
                    model = "",
                    serial = ""
                )
            }
            val cleaned = rawTrimmed.uppercase()
            val hjMatch = Regex("^HJ-(?:5G-)?([A-Z0-9]{4,12})$").matchEntire(cleaned)
            if (hjMatch != null) {
                val suffix = hjMatch.groupValues[1]
                return BikeQr(
                    name = "HJ-$suffix",
                    ssid = "DIRECT-HJ-5G-$suffix",
                    password = "12345678",
                    model = "",
                    serial = ""
                )
            }
            if (Regex("^[0-9]{6}$").matches(cleaned)) {
                return BikeQr(
                    name = "HJ-$cleaned",
                    ssid = "DIRECT-HJ-5G-$cleaned",
                    password = "12345678",
                    model = "",
                    serial = ""
                )
            }
            return null
        }

        private fun parseStandardWifiQr(input: String): BikeQr? {
            val body = input.substring(5)
            val fields = mutableMapOf<String, String>()
            val token = StringBuilder()
            var escaped = false

            fun flushToken() {
                val part = token.toString()
                token.setLength(0)
                val colon = part.indexOf(':')
                if (colon > 0) {
                    val key = part.substring(0, colon).uppercase()
                    val value = part.substring(colon + 1)
                    fields[key] = value
                }
            }

            for (ch in body) {
                if (escaped) {
                    token.append(ch)
                    escaped = false
                } else if (ch == '\\') {
                    escaped = true
                } else if (ch == ';') {
                    flushToken()
                } else {
                    token.append(ch)
                }
            }
            if (token.isNotEmpty()) flushToken()

            val ssid = fields["S"]?.trim()?.trim('"').orEmpty()
            if (ssid.isEmpty()) return null
            val name = if (ssid.startsWith("DIRECT-", ignoreCase = true)) {
                ssid.substring(7).ifEmpty { ssid }
            } else {
                ssid
            }
            val auth = fields["T"]?.trim()?.uppercase().orEmpty()
            val rawPass = fields["P"].orEmpty()
            val pass = if (auth == "NOPASS" || auth == "NONE") "" else rawPass
            return BikeQr(
                name = name,
                ssid = ssid,
                password = pass,
                model = "",
                serial = ""
            )
        }

        private fun decodeUrlComponent(input: String): String {
            if (!input.contains('%')) return input
            val bytes = ByteArray(input.length * 3)
            var outLen = 0
            var i = 0
            while (i < input.length) {
                val c = input[i]
                if (c == '%' && i + 2 < input.length) {
                    val hex = input.substring(i + 1, i + 3)
                    val code = hex.toIntOrNull(16)
                    if (code != null) {
                        bytes[outLen++] = code.toByte()
                        i += 3
                        continue
                    }
                }
                val utf8 = c.toString().encodeToByteArray()
                utf8.copyInto(bytes, destinationOffset = outLen)
                outLen += utf8.size
                i++
            }
            return bytes.decodeToString(0, outLen)
        }
    }
}

