package com.qgming.zlib.core.network

import java.net.InetAddress
import kotlin.test.Test
import kotlin.test.assertEquals
import okhttp3.Dns

class PreferIpv4DnsTest {
    @Test
    fun `places ipv4 addresses ahead of ipv6 while preserving relative order`() {
        val v6a = InetAddress.getByAddress("example.test", byteArrayOf(0x20, 0x01, 0x0d, 0xb8.toByte(), 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1))
        val v4a = InetAddress.getByAddress("example.test", byteArrayOf(192.toByte(), 0, 2, 1))
        val v6b = InetAddress.getByAddress("example.test", byteArrayOf(0x20, 0x01, 0x0d, 0xb8.toByte(), 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 2))
        val v4b = InetAddress.getByAddress("example.test", byteArrayOf(192.toByte(), 0, 2, 2))

        val dns = PreferIpv4Dns(Dns { listOf(v6a, v4a, v6b, v4b) })

        assertEquals(listOf(v4a, v4b, v6a, v6b), dns.lookup("example.test"))
    }

    @Test
    fun `keeps ipv6-only answers intact`() {
        val v6 = InetAddress.getByAddress("ipv6.test", byteArrayOf(0x20, 0x01, 0x0d, 0xb8.toByte(), 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 9))
        val dns = PreferIpv4Dns(Dns { listOf(v6) })

        assertEquals(listOf(v6), dns.lookup("ipv6.test"))
    }

    @Test
    fun `returns single address directly without reordering`() {
        val v4 = InetAddress.getByAddress("single.test", byteArrayOf(198.toByte(), 51, 100, 1))
        val dns = PreferIpv4Dns(Dns { listOf(v4) })

        assertEquals(listOf(v4), dns.lookup("single.test"))
    }
}
