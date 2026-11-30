package com.oscar.endulink.group

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import com.oscar.endulink.bike.AndroidBikeKeysStorage
import com.oscar.endulink.platform.AndroidAppContext
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.websocket.WebSockets
import okhttp3.Dns
import java.net.InetAddress
import java.net.Socket
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.SocketFactory

actual fun createGroupHttpClient(): HttpClient {
    ensureCellularNetworkRequested()
    return HttpClient(OkHttp) {
        install(WebSockets) {
            pingInterval = 30_000L
        }
        engine {
            config {
                socketFactory(SmartInternetSocketFactory())
                dns(SmartInternetDns())
                connectTimeout(12, TimeUnit.SECONDS)
                readTimeout(0, TimeUnit.MILLISECONDS)
                writeTimeout(12, TimeUnit.SECONDS)
            }
        }
    }
}

actual fun createInternetHttpClient(
    connectTimeoutSec: Long,
    readTimeoutSec: Long
): HttpClient {
    ensureCellularNetworkRequested()
    return HttpClient(OkHttp) {
        engine {
            config {
                socketFactory(SmartInternetSocketFactory())
                dns(SmartInternetDns())
                connectTimeout(connectTimeoutSec.coerceIn(3, 30), TimeUnit.SECONDS)
                readTimeout(readTimeoutSec.coerceIn(3, 30), TimeUnit.SECONDS)
                writeTimeout(connectTimeoutSec.coerceIn(3, 30), TimeUnit.SECONDS)
            }
        }
    }
}

@Volatile
private var activeCellularNetwork: Network? = null
private val cellularRequestStarted = AtomicBoolean(false)

/**
 * Mantiene disponible una referencia activa a la red móvil (4G/5G) cuando el dispositivo
 * está conectado simultáneamente al Wi-Fi local sin Internet del cuadro TFT de la moto.
 */
private fun ensureCellularNetworkRequested() {
    val ctx = AndroidAppContext.appContext ?: AndroidBikeKeysStorage.appContext ?: return
    if (!cellularRequestStarted.compareAndSet(false, true)) return
    runCatching {
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        val req = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_CELLULAR)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        cm.requestNetwork(
            req,
            object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    activeCellularNetwork = network
                }

                override fun onLost(network: Network) {
                    if (activeCellularNetwork == network) {
                        activeCellularNetwork = null
                    }
                }
            }
        )
    }.onFailure {
        cellularRequestStarted.set(false)
    }
}

@Suppress("DEPRECATION")
private fun findBestInternetNetwork(): Network? {
    ensureCellularNetworkRequested()
    val ctx = AndroidAppContext.appContext ?: AndroidBikeKeysStorage.appContext ?: return null
    val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return null
    val all = cm.allNetworks

    // 1. Preferir cualquier red con Internet validado (p.ej. 4G/5G cuando el Wi-Fi es el de la moto)
    val validated = all.firstOrNull { net ->
        val caps = cm.getNetworkCapabilities(net) ?: return@firstOrNull false
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }
    if (validated != null) return validated

    // 2. Red celular mantenida activamente mediante NetworkCallback
    activeCellularNetwork?.let { cellNet ->
        val caps = cm.getNetworkCapabilities(cellNet)
        if (caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
            return cellNet
        }
    }

    // 3. Si el Wi-Fi activo es de la moto (sin validación), forzar enlace por red celular si existe
    val cellular = all.firstOrNull { net ->
        val caps = cm.getNetworkCapabilities(net) ?: return@firstOrNull false
        caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }
    return cellular
}

private class SmartInternetSocketFactory : SocketFactory() {
    private val defaultFactory: SocketFactory = getDefault()

    private fun delegate(): SocketFactory {
        return findBestInternetNetwork()?.socketFactory ?: defaultFactory
    }

    override fun createSocket(): Socket = delegate().createSocket()

    override fun createSocket(host: String, port: Int): Socket =
        delegate().createSocket(host, port)

    override fun createSocket(host: String, port: Int, localHost: InetAddress, localPort: Int): Socket =
        delegate().createSocket(host, port, localHost, localPort)

    override fun createSocket(host: InetAddress, port: Int): Socket =
        delegate().createSocket(host, port)

    override fun createSocket(address: InetAddress, port: Int, localAddress: InetAddress, localPort: Int): Socket =
        delegate().createSocket(address, port, localAddress, localPort)
}

private class SmartInternetDns : Dns {
    override fun lookup(hostname: String): List<InetAddress> {
        val net = findBestInternetNetwork()
        if (net != null) {
            try {
                val resolved = net.getAllByName(hostname)
                if (resolved.isNotEmpty()) return resolved.toList()
            } catch (_: Exception) {}
        }
        return Dns.SYSTEM.lookup(hostname)
    }
}
