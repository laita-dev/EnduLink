package com.oscar.endulink.bike

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import java.io.InputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.ConcurrentHashMap

object AndroidSocketBinder {
    @Volatile
    var wifiNetwork: Network? = null

    val wifiNetworks = ConcurrentHashMap<Network, LinkProperties>()

    @Suppress("DEPRECATION")
    fun findLiveWifiNetworkForHost(cm: ConnectivityManager?, host: String): Network? {
        if (cm == null) return wifiNetwork
        val hostPrefix = host.substringBeforeLast('.', missingDelimiterValue = "")
            .takeIf { it.count { ch -> ch == '.' } == 2 }

        // Limpiar redes que ya no tienen transporte Wi-Fi activo
        val candidates = LinkedHashSet<Network>()
        wifiNetwork?.let { candidates.add(it) }
        candidates.addAll(wifiNetworks.keys)
        try {
            cm.allNetworks.forEach { candidates.add(it) }
        } catch (_: Exception) {}

        val liveWifis = mutableListOf<Network>()
        for (net in candidates) {
            val isLiveWifi = try {
                cm.getNetworkCapabilities(net)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
            } catch (_: Exception) {
                false
            }
            if (isLiveWifi) {
                liveWifis.add(net)
            } else {
                wifiNetworks.remove(net)
                if (wifiNetwork == net) wifiNetwork = null
            }
        }

        if (hostPrefix != null) {
            for (net in liveWifis) {
                val lp = wifiNetworks[net] ?: try {
                    cm.getLinkProperties(net)?.also { wifiNetworks[net] = it }
                } catch (_: Exception) {
                    null
                }
                val hasMatchingIpv4 = lp?.linkAddresses?.any { la ->
                    val addr = la.address
                    addr is Inet4Address && addr.hostAddress?.startsWith("$hostPrefix.") == true
                } == true
                if (hasMatchingIpv4) {
                    wifiNetwork = net
                    return net
                }
            }
        }

        val fallback = liveWifis.firstOrNull()
        wifiNetwork = fallback
        return fallback
    }
}

class AndroidBikeSocket(private val socket: Socket) : BikeSocket {
    private val inputStream: InputStream = socket.getInputStream()
    private val outputStream: OutputStream = socket.getOutputStream()

    override val remoteIP: String?
        get() = socket.inetAddress?.hostAddress

    override val localIP: String?
        get() = socket.localAddress?.hostAddress

    override fun readFully(length: Int): ByteArray {
        if (length == 0) return ByteArray(0)
        val buffer = ByteArray(length)
        var offset = 0
        while (offset < length) {
            val bytesRead = try {
                inputStream.read(buffer, offset, length - offset)
            } catch (e: SocketTimeoutException) {
                throw BikeWireException.Timeout("Tiempo de lectura agotado")
            }
            if (bytesRead == -1) {
                throw BikeWireException.Eof()
            }
            offset += bytesRead
        }
        return buffer
    }

    override fun writeAll(data: ByteArray) {
        if (data.isEmpty()) return
        try {
            outputStream.write(data)
            outputStream.flush()
        } catch (e: SocketTimeoutException) {
            throw BikeWireException.Timeout("Tiempo de escritura agotado")
        } catch (e: Exception) {
            throw BikeWireException.Io("Error enviando datos: ${e.message}")
        }
    }

    override fun setReceiveTimeout(ms: Int) {
        socket.soTimeout = ms
    }

    override fun setSendTimeout(ms: Int) {
        // En sockets Java estándar, SO_TIMEOUT aplica a lectura
    }

    override fun configureForVideoStream() {
        try {
            socket.tcpNoDelay = true
            socket.sendBufferSize = 96 * 1024
        } catch (_: Exception) {}
        try {
            socket.trafficClass = 0x10 // IPTOS_LOWDELAY
        } catch (_: Exception) {}
    }

    override fun close() {
        try {
            socket.close()
        } catch (_: Exception) {}
    }
}

class AndroidBikeServerSocket(private val serverSocket: ServerSocket) : BikeServerSocket {
    override fun acceptClient(): BikeSocket {
        val client = serverSocket.accept()
        client.tcpNoDelay = true
        client.keepAlive = true
        return AndroidBikeSocket(client)
    }

    override fun close() {
        try {
            serverSocket.close()
        } catch (_: Exception) {}
    }
}

actual object BikeSocketFactory {
    actual fun createServer(port: Int, backlog: Int): BikeServerSocket {
        val server = ServerSocket()
        server.reuseAddress = true
        server.bind(InetSocketAddress(port), backlog)
        return AndroidBikeServerSocket(server)
    }

    actual fun connectTCP(host: String, port: Int, interfaceName: String?, timeoutMs: Int): BikeSocket {
        val socket = Socket()
        socket.tcpNoDelay = true
        socket.keepAlive = true

        // En Android, si estamos conectados a un Wi-Fi sin Internet (la pantalla de la moto),
        // atamos el socket TCP saliente a la interfaz Wi-Fi activa de esa subred para evitar
        // que el sistema lo desvíe al 4G/5G o quede unido a un Network caducado tras apagar la moto.
        if (!host.startsWith("127.")) {
            val ctx = com.oscar.endulink.platform.AndroidAppContext.appContext ?: AndroidBikeKeysStorage.appContext
            val cm = ctx?.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            val targetNetwork = AndroidSocketBinder.findLiveWifiNetworkForHost(cm, host)
            if (targetNetwork != null) {
                try {
                    targetNetwork.bindSocket(socket)
                } catch (_: Exception) {
                    AndroidSocketBinder.wifiNetworks.remove(targetNetwork)
                    if (AndroidSocketBinder.wifiNetwork == targetNetwork) {
                        AndroidSocketBinder.wifiNetwork = null
                    }
                    try {
                        AndroidSocketBinder.findLiveWifiNetworkForHost(cm, host)?.bindSocket(socket)
                    } catch (_: Exception) {}
                }
            }
        }

        socket.connect(InetSocketAddress(host, port), timeoutMs)
        return AndroidBikeSocket(socket)
    }
}

