package com.smartorganizer.agent.bridge

import java.net.Inet4Address
import java.net.NetworkInterface

fun lanIpv4Address(): String? {
    val interfaces = NetworkInterface.getNetworkInterfaces() ?: return null
    for (nif in interfaces) {
        if (!nif.isUp || nif.isLoopback) continue
        for (address in nif.inetAddresses) {
            if (address is Inet4Address &&
                !address.isLoopbackAddress &&
                !address.isLinkLocalAddress
            ) {
                return address.hostAddress
            }
        }
    }
    return null
}
