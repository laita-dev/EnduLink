package com.oscar.endulink.bike

import com.oscar.endulink.platform.AdaptiveBitrateController
import com.oscar.endulink.trail.SettingsStore
import kotlin.test.*

class MockBikeSocket(val incomingData: ByteArray = ByteArray(0)) : BikeSocket {
    override val remoteIP: String? = "192.168.1.1"
    override val localIP: String? = "192.168.1.2"

    private var readOffset = 0
    val writtenBytes = ArrayList<Byte>()

    override fun readFully(length: Int): ByteArray {
        if (length == 0) return ByteArray(0)
        if (readOffset + length > incomingData.size) {
            throw BikeWireException.Eof("Not enough mock data")
        }
        val slice = incomingData.copyOfRange(readOffset, readOffset + length)
        readOffset += length
        return slice
    }

    override fun writeAll(data: ByteArray) {
        for (b in data) writtenBytes.add(b)
    }

    override fun setReceiveTimeout(ms: Int) {}
    override fun setSendTimeout(ms: Int) {}
    override fun close() {}
}

class BikeWireTest {

    @Test
    fun testPxcReadAndWrite() {
        val outSock = MockBikeSocket()
        val payload = "Hello Moto".encodeToByteArray()
        val cmd = Pxc.bikeInfo

        Pxc.write(outSock, cmd, payload)
        val rawWritten = outSock.writtenBytes.toByteArray()

        assertEquals(Pxc.HEADER_SIZE + payload.size, rawWritten.size)

        val inSock = MockBikeSocket(rawWritten)
        val readMsg = Pxc.read(inSock)

        assertEquals(cmd, readMsg.command)
        assertEquals("Hello Moto", readMsg.text)
    }

    @Test
    fun testPxcInvalidChecksumThrows() {
        val badHeader = ByteArray(Pxc.HEADER_SIZE)
        // command = 1
        badHeader[0] = 1
        // length = 16
        badHeader[4] = 16
        // check = 0 (debería ser 1 ^ 16 = 17)
        badHeader[8] = 0

        val inSock = MockBikeSocket(badHeader)
        assertFailsWith<BikeWireException.ProtocolMismatch> {
            Pxc.read(inSock)
        }
    }

    @Test
    fun testRvReadAndWrite() {
        val outSock = MockBikeSocket()
        val payload = byteArrayOf(1, 2, 3, 4)
        val cmd = Rv.configure

        Rv.write(outSock, cmd, payload)
        val rawWritten = outSock.writtenBytes.toByteArray()

        assertEquals(Rv.HEADER_SIZE + payload.size, rawWritten.size)

        val inSock = MockBikeSocket(rawWritten)
        val readMsg = Rv.read(inSock)

        assertEquals(cmd, readMsg.command)
        assertTrue(payload.contentEquals(readMsg.body))
    }

    @Test
    fun testPictureRequestParsingAndReply() {
        val body = ByteArrayOutput()
        body.writeInt16LE(592.toShort())  // width
        body.writeInt16LE(816.toShort())  // height
        body.writeInt32LE(15)            // fps
        body.writeInt32LE(2)             // encoder H.264
        body.writeInt32LE(0)             // unused
        body.writeInt32LE(3_000_000)     // bitrate
        // 24 bytes up to here
        // bytes 24..31
        body.writeBytes(byteArrayOf(0, 0, 0, 0, 0, 0, 0, 0))

        val req = PictureRequest.parse(body.toByteArray())
        assertEquals(592, req.width)
        assertEquals(816, req.height)
        assertEquals(592, req.encodedWidth)
        assertEquals(816, req.encodedHeight)
        assertEquals(15, req.fps)
        assertEquals(2, req.encoder)

        val reply = req.reply()
        assertEquals(8, reply.size)
        assertEquals(2, reply.readInt32LE(0))
        assertEquals(592.toShort(), reply.readInt16LE(4))
        assertEquals(816.toShort(), reply.readInt16LE(6))
    }

    @Test
    fun testBikeQrParsing() {
        val url = "http://www.carbit.com.cn/down6/index.html?modelid=37512&sn=ABC12345&action=9&ssid=DIRECT-HJ-5G-123456&pwd=password99&auth=WPA-PSK&name=HJ-5G-123456"
        val qr = BikeQr.parse(url)

        assertNotNull(qr)
        assertEquals("HJ-5G-123456", qr.name)
        assertEquals("DIRECT-HJ-5G-123456", qr.ssid)
        assertEquals("password99", qr.password)
        assertEquals("37512", qr.model)
        assertEquals("ABC12345", qr.serial)

        val wifiQr = BikeQr.parse("WIFI:T:WPA;S:DIRECT-HJ-5G-RIEJU307;P:clave\\;123;;")
        assertNotNull(wifiQr)
        assertEquals("DIRECT-HJ-5G-RIEJU307", wifiQr.ssid)
        assertEquals("HJ-5G-RIEJU307", wifiQr.name)
        assertEquals("clave;123", wifiQr.password)

        val noPwdCarbit = BikeQr.parse("http://www.carbit.com.cn/down6/index.html?name=HJ-064441&modelid=37512")
        assertNotNull(noPwdCarbit)
        assertEquals("HJ-064441", noPwdCarbit.name)
        assertEquals("DIRECT-HJ-5G-064441", noPwdCarbit.ssid)
        assertEquals("12345678", noPwdCarbit.password)

        val accountQr = BikeQr.parse("HJ-064441")
        assertNotNull(accountQr)
        assertEquals("DIRECT-HJ-5G-064441", accountQr.ssid)
        assertEquals("12345678", accountQr.password)

        val stdWifi = BikeQr.parse("WIFI:S:DIRECT-HJ-5G-064441;T:WPA;P:12345678;;")
        assertNotNull(stdWifi)
        assertEquals("DIRECT-HJ-5G-064441", stdWifi.ssid)
        assertEquals("12345678", stdWifi.password)

        assertNull(BikeQr.parse("texto cualquiera sin formato"))
        assertTrue(BikeQr.isAppDownloadOnlyQr("http://www.carbit.com.cn/down6/index.html"))
        assertFalse(BikeQr.isAppDownloadOnlyQr(url))
    }

    @Test
    fun testBikeQrEdgeCasesFragmentsUtf8CaseAndJson() {
        // 1. Fragmento # al final no debe pegarse a la clave ni al SSID
        val withFrag = "http://www.carbit.com.cn/down6/index.html?ssid=DIRECT-HJ-5G-998877&pwd=claveMoto24#wechat_redirect"
        val parsedFrag = BikeQr.parse(withFrag)
        assertNotNull(parsedFrag)
        assertEquals("DIRECT-HJ-5G-998877", parsedFrag.ssid)
        assertEquals("claveMoto24", parsedFrag.password)
        assertTrue(parsedFrag.hasValidWpaPassword)

        // 2. Decodificación UTF-8 multibyte (%C3%B1 -> ñ)
        val utf8Url = "https://carbit.cn/app?wifiName=DIRECT-Espa%C3%B1a5G&wifiPwd=pi%C3%B1on2026"
        val parsedUtf8 = BikeQr.parse(utf8Url)
        assertNotNull(parsedUtf8)
        assertEquals("DIRECT-España5G", parsedUtf8.ssid)
        assertEquals("piñon2026", parsedUtf8.password)

        // 3. Preservación de mayúsculas/minúsculas exactas en SSID directo (802.11 es case-sensitive)
        val mixedCaseSsid = BikeQr.parse("DIRECT-hj-5g-AbCd12")
        assertNotNull(mixedCaseSsid)
        assertEquals("DIRECT-hj-5g-AbCd12", mixedCaseSsid.ssid)

        // 4. Payload JSON y validación de longitud WPA
        val jsonQr = BikeQr.parse("""{"ssid":"DIRECT-CFMOTO-450","pwd":"short"}""")
        assertNotNull(jsonQr)
        assertEquals("DIRECT-CFMOTO-450", jsonQr.ssid)
        assertFalse(jsonQr.hasValidWpaPassword)
    }

    @Test
    fun testAdaptiveBitrateControllerClampingAndCongestionRecovery() {
        // Rieju 307: 592x816 con techo nativo 4_194_304 bps
        val riejuReq = PictureRequest(
            width = 592,
            height = 816,
            fps = 0,
            encoder = 2,
            bitRate = 4_194_304,
            orientation = 0,
            displayId = 0,
            extended = 0,
            signedId = "",
            hasExplicitBitRate = true
        )
        val abr = AdaptiveBitrateController()

        // En Auto (0) usa 2.5 Mbps nominales
        assertEquals(2_500_000, abr.reset(riejuReq, customBitrateKbps = 0))

        // Al subir a 5 Mbps (5000 kbps), respeta el techo de buffer del TFT (4_194_304 bps) sin desbordarlo
        val maxBps = abr.updateUserPreference(customBitrateKbps = 5000)
        assertEquals(4_194_304, maxBps)

        // Si un envío TCP se bloquea 180 ms por congestión Wi-Fi, reduce el bitrate inmediatamente
        val reduced1 = abr.onFrameSent(sendDurationMs = 180L, nowMs = 1_000L)
        assertTrue(reduced1 < maxBps, "Debería reducir bitrate ante bloqueo TCP ($reduced1 vs $maxBps)")
        assertTrue(abr.shouldApplyToHardware(maxBps))

        // Cuando el enlace Wi-Fi vuelve a ir fluido (<= 28 ms sostenidos), recupera gradualmente hacia el techo
        var current = reduced1
        var clockMs = 3_000L
        repeat(120) {
            clockMs += 70L
            current = abr.onFrameSent(sendDurationMs = 8L, nowMs = clockMs)
        }
        assertEquals(maxBps, current)
    }

    @Test
    fun testLanTestingSettingMigrationAndExplicitDisable() {
        val legacyFalse = SettingsStore.decodeSettings("""{"allowLocalLanTesting":false}""")
        assertTrue(legacyFalse.allowLocalLanTesting)
        assertFalse(legacyFalse.lanTestingDefaultApplied)

        val explicitFalse = SettingsStore.decodeSettings(
            """{"allowLocalLanTesting":false,"lanTestingDefaultApplied":true}"""
        )
        assertFalse(explicitFalse.allowLocalLanTesting)
        assertTrue(explicitFalse.lanTestingDefaultApplied)
    }

    @Test
    fun testRieju2027GatewaySubnetRecognizedWithoutSsid() {
        val snap = WifiSnapshot(
            phoneIP = "192.168.13.20",
            gatewayCandidateIP = "192.168.13.1",
            ssid = "<unknown ssid>",
            interfaceName = "wlan0"
        )
        assertTrue(snap.isLikelyBikeWifi())

        val homeWifi = WifiSnapshot(
            phoneIP = "192.168.1.40",
            gatewayCandidateIP = "192.168.1.1",
            ssid = "MiRouterCasa",
            interfaceName = "wlan0"
        )
        assertFalse(homeWifi.isLikelyBikeWifi())
    }

    @Test
    fun testTftHudLayoutSwapNormalizationAndPresets() {
        val standard = TftHudLayoutConfig.fromPreset(TftHudPreset.STANDARD)
        assertEquals(TftHudSlot.BOTTOM_LEFT, standard.speedSlot)
        assertEquals(TftHudSlot.TOP_LEFT, standard.navSummarySlot)
        assertTrue(standard.matchesPreset(TftHudPreset.STANDARD))

        // Al mover Velocidad a TOP_LEFT, Progreso de ruta se intercambia automáticamente a BOTTOM_LEFT
        val swapped = standard.assignSlot(TftHudBlock.SPEED, TftHudSlot.TOP_LEFT)
        assertEquals(TftHudSlot.TOP_LEFT, swapped.speedSlot)
        assertEquals(TftHudSlot.BOTTOM_LEFT, swapped.navSummarySlot)
        assertEquals(4, setOf(swapped.speedSlot, swapped.altitudeSlot, swapped.statusSlot, swapped.navSummarySlot).size)

        // JSON corrupto con todos los bloques en la misma esquina se normaliza a 4 esquinas únicas
        val corrupted = TftHudLayoutConfig(
            speedSlot = TftHudSlot.TOP_LEFT,
            altitudeSlot = TftHudSlot.TOP_LEFT,
            statusSlot = TftHudSlot.TOP_LEFT,
            navSummarySlot = TftHudSlot.TOP_LEFT
        ).normalized()
        assertEquals(4, setOf(corrupted.speedSlot, corrupted.altitudeSlot, corrupted.statusSlot, corrupted.navSummarySlot).size)

        val inverted = TftHudLayoutConfig.fromPreset(TftHudPreset.INVERTED)
        assertEquals(TftTurnCardPosition.TOP, inverted.turnCardPosition)
        assertEquals(TftHudSlot.TOP_LEFT, inverted.speedSlot)

        val minimal = TftHudLayoutConfig.fromPreset(TftHudPreset.MINIMAL)
        assertFalse(minimal.showAltitude)
        assertFalse(minimal.showBattery)
        assertTrue(minimal.showSpeed)
        assertTrue(minimal.showClock)
    }

    @Test
    fun testTftHudLayoutSolverAvoidsOverlapAndExpandsWhenCornersHidden() {
        fun overlaps(a: TftHudRect, b: TftHudRect): Boolean =
            a.left < b.right && a.right > b.left && a.top < b.bottom && a.bottom > b.top

        // Comprobar los 3 presets sin solapamientos en 592x816
        for (preset in TftHudPreset.entries) {
            val cfg = TftHudLayoutConfig.fromPreset(preset)
            val solved = TftHudLayoutSolver.solve(
                vw = 592f,
                vh = 816f,
                rawLayout = cfg,
                speedVisible = cfg.showSpeed,
                speedW = 140f,
                speedH = 68f,
                altitudeVisible = cfg.showAltitude,
                altitudeW = 146f,
                altitudeH = 58f,
                clockVisible = cfg.showClock,
                clockW = 68f,
                batteryVisible = cfg.showBattery,
                batteryW = 98f,
                statusH = 38f,
                navVisible = cfg.showNavSummary,
                navDesiredW = 240f,
                navH = 58f,
                groupBadgeVisible = true
            )
            val corners = listOfNotNull(solved.speedRect, solved.altitudeRect, solved.statusGroupRect, solved.navSummaryRect)
            for (i in corners.indices) {
                for (j in i + 1 until corners.size) {
                    assertFalse(overlaps(corners[i], corners[j]), "Solapamiento en preset $preset entre $i y $j")
                }
            }
            val turnRect = solved.resolveCenterCardRect(cardHeight = 50f, minInlineWidth = 135f)
            assertNotNull(turnRect, "La tarjeta central debe caber en preset $preset")
        }

        // Al ocultar Altitud en Estándar, la franja inferior central se extiende hasta el borde derecho
        val noAlt = TftHudLayoutConfig(showAltitude = false)
        val solvedNoAlt = TftHudLayoutSolver.solve(
            vw = 592f,
            vh = 816f,
            rawLayout = noAlt,
            speedVisible = true,
            speedW = 140f,
            speedH = 68f,
            altitudeVisible = false,
            altitudeW = 146f,
            altitudeH = 58f,
            clockVisible = true,
            clockW = 68f,
            batteryVisible = true,
            batteryW = 98f,
            statusH = 38f,
            navVisible = true,
            navDesiredW = 220f,
            navH = 44f,
            groupBadgeVisible = false
        )
        assertEquals(592f - TftHudLayoutSolver.MARGIN_X, solvedNoAlt.bottomCenterRight)
        assertTrue(solvedNoAlt.bottomCenterRight - solvedNoAlt.bottomCenterLeft > 400f)
    }
}

