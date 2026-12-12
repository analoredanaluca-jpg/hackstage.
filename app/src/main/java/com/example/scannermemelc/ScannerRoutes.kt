package com.example.scannermemelc

import android.net.Network
import com.example.memelcscanare.gateClient
import okhttp3.Dns
import okhttp3.OkHttpClient
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap

/** Probe only the configured HTTPS server. Never bind the whole app to a network. */
internal class ScannerRoutes {
    private val alternatives = ConcurrentHashMap<Network, OkHttpClient>()
    @Volatile private var selected: Network? = null
    val client get() = selected?.let { alternatives[it] } ?: gateClient

    fun add(network: Network) {
        alternatives[network] = gateClient.newBuilder()
            .socketFactory(network.socketFactory)
            .dns(object : Dns {
                override fun lookup(hostname: String): List<InetAddress> = try {
                    network.getAllByName(hostname).toList()
                } catch (missing: UnknownHostException) {
                    if (hostname != "hackstage-gate.local") throw missing
                    gateClient.dns.lookup(hostname)
                }
            }).build()
    }

    fun remove(network: Network) {
        alternatives.remove(network)
    }

    fun clear() {
        alternatives.clear()
        selected = null
    }

    fun probe(api: FestivalApi): Boolean {
        val current = client
        if (api.healthy(current)) return true
        selected = null
        if (current !== gateClient && api.healthy(gateClient)) return true
        if (!api.server.startsWith("https://", ignoreCase = true)) return false
        for ((network, candidate) in alternatives) {
            if (candidate !== current && api.healthy(candidate)) {
                selected = network
                return true
            }
        }
        return false
    }
}
