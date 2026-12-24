package com.qgming.zlib.core.network

import java.net.Inet4Address
import java.net.InetAddress
import okhttp3.Dns

/**
 * Prefers IPv4 addresses ahead of IPv6 while retaining full IPv6 fallback on IPv6-only networks.
 *
 * Avoids multi-second stalls when a dual-stack network advertises broken or blackholed IPv6 routes
 * to mirror or CDN hosts.
 */
class PreferIpv4Dns(
    private val delegate: Dns = Dns.SYSTEM,
) : Dns {
    override fun lookup(hostname: String): List<InetAddress> {
        val addresses = delegate.lookup(hostname)
        if (addresses.size <= 1) return addresses
        val ipv4 = ArrayList<InetAddress>(addresses.size)
        val other = ArrayList<InetAddress>(addresses.size)
        for (address in addresses) {
            if (address is Inet4Address) ipv4.add(address) else other.add(address)
        }
        if (ipv4.isEmpty() || other.isEmpty()) return addresses
        ipv4.addAll(other)
        return ipv4
    }
}
