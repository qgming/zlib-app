package com.qgming.zlib.core.network

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DomainPolicyTest {

    @Test
    fun `built-in suffixes and their subdomains are allowed`() {
        assertTrue(DomainPolicy.isAllowed("z-lib.gd"))
        assertTrue(DomainPolicy.isAllowed("de1.z-lib.gd"))
        assertTrue(DomainPolicy.isAllowed("Z-LIB.GD"))
        assertFalse(DomainPolicy.isAllowed("z-lib.gd.evil.com"))
        assertFalse(DomainPolicy.isAllowed("evilz-lib.gd"))
    }

    @Test
    fun `directly usable hosts are probed first`() {
        assertEquals(34, DomainPolicy.BUILT_IN_SUFFIXES.size)
        assertEquals(
            listOf("zlib.bz", "librella.tw", "lexlib.tw", "lexlib.fi", "bookabooki.fi", "librella.fi", "bookabooki.tw"),
            DomainPolicy.DEFAULT_PROBE_HOSTS.take(7),
        )
        assertEquals(DomainPolicy.DEFAULT_PROBE_HOSTS.distinct(), DomainPolicy.DEFAULT_PROBE_HOSTS)
        // DiamWall-protected hosts come last (ADR-066/138).
        assertEquals(
            listOf("z-library.im", "z-lib.sk", "z-library.sk", "1lib.sk"),
            DomainPolicy.DEFAULT_PROBE_HOSTS.takeLast(4),
        )
        assertTrue(DomainPolicy.isBuiltIn("librella.tw"))
        assertTrue(DomainPolicy.isBuiltIn("z-lib.fo"))
        assertTrue(DomainPolicy.isBuiltIn("z-library.hn"))
        assertTrue(DomainPolicy.isBuiltIn("z-lib.bz"))
        assertTrue(DomainPolicy.isBuiltIn("library-access.sk"))
        assertTrue(DomainPolicy.isBuiltIn("japanese-books.sk"))
        assertTrue(DomainPolicy.isBuiltIn("z101.by"))
        assertTrue(DomainPolicy.isBuiltIn("z-library.gy"))
        assertTrue(DomainPolicy.isAllowed("www.librella.tw"))
        assertTrue(DomainPolicy.isAllowed("zh.z101.by"))
        assertFalse(DomainPolicy.isAllowed("librella.tw.evil.test"))
        assertFalse(DomainPolicy.isAllowed("z101.by.evil.test"))
        // Removed dead/expired hosts and known scam hosts must not be allowed (ADR-138).
        listOf("z-lib.fm", "zlib.re", "ireadhuang.sbs", "adsblaze.com", "z-library.biz", "zlib.li").forEach { removed ->
            assertFalse(DomainPolicy.isBuiltIn(removed), "should not be built-in: $removed")
            assertFalse(DomainPolicy.isAllowed(removed), "should not be allowed: $removed")
        }
        assertTrue(DomainPolicy.DEFAULT_PROBE_HOSTS.all { DomainPolicy.isBuiltIn(it) })
        assertEquals(DomainPolicy.BUILT_IN_SUFFIXES.toSet(), DomainPolicy.DEFAULT_PROBE_HOSTS.toSet())
    }

    @Test
    fun `community catalog entries are directly allowed by exact host only`() {
        val community = DomainPolicy.COMMUNITY_MIRROR_HOSTS
        assertEquals(32, community.size)
        assertEquals(community.distinct(), community)
        assertTrue(community.all { it == DomainPolicy.normalizeHostInput(it) })
        assertTrue(community.all(DomainPolicy::isCatalogHost))
        assertTrue(community.none(DomainPolicy::isBuiltIn))
        assertTrue(community.all { DomainPolicy.isAllowed(it) })
        assertTrue(community.none { DomainPolicy.isAllowed("sub.$it") })
        assertTrue(DomainPolicy.isCatalogHost("z-library.gy"))
        assertFalse(DomainPolicy.isCatalogHost("zh.z-library.gy"))
        assertTrue(DomainPolicy.isCommunityMirror("libb.la"))
        assertFalse(DomainPolicy.isCommunityMirror("sub.libb.la"))
        assertFalse(DomainPolicy.isCatalogHost("sub.libb.la"))
        assertFalse(DomainPolicy.isCatalogHost("libb.la.example.test"))
        assertTrue(DomainPolicy.isAllowed("libb.la"))
        assertFalse(DomainPolicy.isAllowed("sub.libb.la"))
        assertTrue(DomainPolicy.validateCustomHost("libb.la") is com.qgming.zlib.core.common.AppResult.Failure)
    }

    @Test
    fun `known domain families are recognised for redirect verification`() {
        assertTrue(DomainPolicy.isKnownDomainFamily("z-library.sk"))
        assertTrue(DomainPolicy.isKnownDomainFamily("www.z-lib.gd"))
        assertFalse(DomainPolicy.isKnownDomainFamily("phish.test"))
        assertFalse(DomainPolicy.isKnownDomainFamily("z-library.sk.evil.test"))
    }

    @Test
    fun `custom mirrors trust the exact host only`() {
        val custom = setOf("mirror.example.com")
        assertTrue(DomainPolicy.isAllowed("mirror.example.com", custom))
        assertFalse(DomainPolicy.isAllowed("sub.mirror.example.com", custom))
        assertFalse(DomainPolicy.isAllowed("mirror.example.com.evil.test", custom))
    }

    @Test
    fun `host input is normalised`() {
        assertEquals("z-lib.gd", DomainPolicy.normalizeHostInput("z-lib.gd"))
        assertEquals("z-lib.gd", DomainPolicy.normalizeHostInput("https://z-lib.gd/"))
        assertEquals("z-lib.gd", DomainPolicy.normalizeHostInput(" https://Z-LIB.gd "))
        assertNull(DomainPolicy.normalizeHostInput("http://z-lib.gd"))
        assertNull(DomainPolicy.normalizeHostInput("https://z-lib.gd:8443"))
        assertNull(DomainPolicy.normalizeHostInput("https://z-lib.gd/path"))
        assertNull(DomainPolicy.normalizeHostInput("https://user:pass@z-lib.gd"))
        assertNull(DomainPolicy.normalizeHostInput("1.2.3.4"))
        assertNull(DomainPolicy.normalizeHostInput("localhost"))
        assertNull(DomainPolicy.normalizeHostInput("https://singlelabel"))
        assertNull(DomainPolicy.normalizeHostInput("ftp://z-lib.gd"))
        assertNull(DomainPolicy.normalizeHostInput(""))
    }

    @Test
    fun `custom host validation rejects built-in and malformed input`() {
        assertTrue(DomainPolicy.validateCustomHost("mirror.example.org") is com.qgming.zlib.core.common.AppResult.Success)
        assertTrue(DomainPolicy.validateCustomHost("z-lib.gd") is com.qgming.zlib.core.common.AppResult.Failure)
        assertTrue(DomainPolicy.validateCustomHost("http://mirror.example.org") is com.qgming.zlib.core.common.AppResult.Failure)
    }
}
