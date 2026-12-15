package com.example.salibandystreamingapp.infrastructure.remotecamera

import java.net.Inet4Address
import java.net.NetworkInterface

internal object NetworkAddresses {
    /** Non-loopback IPv4 addresses of interfaces that are up (Wi-Fi, hotspot, USB tethering…). */
    fun localIpv4(): List<String> = runCatching {
        NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            .filter { it.isUp && !it.isLoopback }
            .flatMap { nif -> nif.inetAddresses.toList().filterIsInstance<Inet4Address>().map { it.hostAddress.orEmpty() } }
            .filter { it.isNotBlank() }
            .distinct()
    }.getOrDefault(emptyList())
}
