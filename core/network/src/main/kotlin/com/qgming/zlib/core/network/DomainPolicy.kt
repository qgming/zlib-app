package com.qgming.zlib.core.network

import com.qgming.zlib.core.common.appText
import com.qgming.zlib.core.common.R as TextR

import com.qgming.zlib.core.common.AppResult
import okhttp3.HttpUrl

/**
 * Pure host allowlist logic. No Android dependencies, fully unit-tested.
 *
 * Rules (AGENTS.md §3.2, docs/EAPI.md §3):
 * - HTTPS only, no port/path/query/userinfo, no IP literal, no single-label host.
 * - Built-in entries trust the exact host and its subdomains.
 * - User mirrors trust the exact host only.
 */
object DomainPolicy {

    /** Built-in suffixes from AGENTS.md §3.2 (ADR-138). */
    val BUILT_IN_SUFFIXES: List<String> = listOf(
        "1lib.sk",
        "article.sk",
        "articles.sk",
        "bookabooki.fi",
        "bookabooki.tw",
        "czechbooks.sk",
        "frenchbooks.sk",
        "german-books.sk",
        "italian-books.sk",
        "japanese-books.sk",
        "lexlib.fi",
        "lexlib.tw",
        "library-access.sk",
        "librella.fi",
        "librella.tw",
        "portuguese-books.sk",
        "spanish-books.sk",
        "thai-books.sk",
        "urdu-books.sk",
        "z-lib.by",
        "z-lib.bz",
        "z-lib.fo",
        "z-lib.gd",
        "z-lib.gl",
        "z-lib.sk",
        "z-library.ec",
        "z-library.gy",
        "z-library.hn",
        "z-library.im",
        "z-library.qa",
        "z-library.sk",
        "z-library.website",
        "z101.by",
        "zlib.bz",
    )

    /**
     * Probed concurrently on first launch (AGENTS.md §3.2). The order is also the failover priority:
     * dual-route (VPN + direct) EAPI hosts come first, followed by fast VPN-reachable official hosts,
     * and DiamWall-protected hosts come last (ADR-065/066/138).
     */
    val DEFAULT_PROBE_HOSTS: List<String> = listOf(
        // Tier 1: Dual-route (VPN + Direct) EAPI healthy
        "zlib.bz",
        "librella.tw",
        "lexlib.tw",
        "lexlib.fi",
        "bookabooki.fi",
        "librella.fi",
        "bookabooki.tw",
        // Tier 2: Fast VPN EAPI healthy
        "z-lib.by",
        "z-library.ec",
        "z-library.website",
        "japanese-books.sk",
        "urdu-books.sk",
        "z101.by",
        "thai-books.sk",
        "frenchbooks.sk",
        "german-books.sk",
        "spanish-books.sk",
        "italian-books.sk",
        "portuguese-books.sk",
        "czechbooks.sk",
        "z-lib.gl",
        "z-library.gy",
        // Tier 3: Secondary VPN EAPI healthy
        "articles.sk",
        "article.sk",
        "z-lib.gd",
        "z-library.qa",
        "z-lib.fo",
        "z-library.hn",
        "z-lib.bz",
        "library-access.sk",
        // Tier 4: Active DiamWall official (manual verification via ADR-108/110)
        "z-library.im",
        "z-lib.sk",
        "z-library.sk",
        "1lib.sk",
    )

    val COMMUNITY_MIRROR_HOSTS: List<String> = listOf(
        "bookroom.lifestyle",
        "bibliotheca.world",
        "bibliotheca.study",
        "bibliotheca.lifestyle",
        "luto.top",
        "bibliotheca.life",
        "anthology.lifestyle",
        "elaborate.monster",
        "s0u1.top",
        "26h2.tech",
        "orangerain.space",
        "zouwu.top",
        "xn--t8j0bxa8hymnb.jp",
        "553211.xyz",
        "loves.works",
        "elaborate.quest",
        "elaborate.wtf",
        "9libmirror.tech",
        "shunfei.shop",
        "elaboratethinking.online",
        "bookorg.tech",
        "booook.me",
        "95427279.xyz",
        "zkoo.site",
        "817523.xyz",
        "toffeeboba.com",
        "interflow.ch",
        "110434.xyz",
        "226272.xyz",
        "86110101.xyz",
        "909190.xyz",
        "libb.la",
    )

    private val communityMirrorHosts = COMMUNITY_MIRROR_HOSTS.toSet()
    private val catalogHosts = DEFAULT_PROBE_HOSTS.toSet() + communityMirrorHosts
    private val hostPattern = Regex("^[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?(\\.[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?)+$")
    private val ipv4Pattern = Regex("^\\d{1,3}(\\.\\d{1,3}){3}$")

    fun isCommunityMirror(host: String): Boolean = host.lowercase() in communityMirrorHosts

    fun isCatalogHost(host: String): Boolean = host.lowercase() in catalogHosts

    fun isBuiltIn(host: String): Boolean {
        val h = host.lowercase()
        return BUILT_IN_SUFFIXES.any { suffix -> h == suffix || h.endsWith(".$suffix") }
    }

    fun isAllowed(host: String, customHosts: Set<String> = emptySet()): Boolean {
        val h = host.lowercase()
        if (isBuiltIn(h) || isCommunityMirror(h)) return true
        return customHosts.any { it.equals(h, ignoreCase = true) }
    }

    /** Identifies a known family in anonymous probe responses without approving the responder. */
    fun isKnownDomainFamily(host: String, known: Set<String> = BUILT_IN_SUFFIXES.toSet()): Boolean {
        val h = host.lowercase().trim()
        if (h.isEmpty()) return false
        return known.any { suffix -> h == suffix || h.endsWith(".$suffix") }
    }

    fun baseUrl(host: String): String = "https://$host"

    fun isStandardHttps(url: HttpUrl): Boolean =
        url.isHttps && url.port == 443 && url.encodedUsername.isEmpty() && url.encodedPassword.isEmpty() &&
            normalizeHostInput(url.host) == url.host

    fun hostFromUrl(url: String): String? = runCatching {
        val uri = java.net.URI(url)
        if (!uri.scheme.equals("https", ignoreCase = true)) return null
        uri.host?.lowercase()
    }.getOrNull()

    /**
     * Accepts a bare host or an `https://host` / `https://host/` input and returns the bare
     * lowercase host. Returns null for anything that violates the allowlist format.
     */
    fun normalizeHostInput(raw: String?): String? {
        val input = raw?.trim().orEmpty()
        if (input.isEmpty()) return null
        val lower = input.lowercase()

        val hostPart = when {
            lower.startsWith("http://") -> return null
            lower.startsWith("https://") -> {
                val rest = input.substring(8)
                val slash = rest.indexOf('/')
                val withoutPath = if (slash < 0) rest else rest.substring(0, slash)
                val path = if (slash < 0) "" else rest.substring(slash)
                if (path.isNotEmpty() && path != "/") return null
                withoutPath
            }
            input.contains("://") -> return null
            else -> input.substringBefore('/').also { if (input.contains('/')) return null }
        }

        if (hostPart.isEmpty()) return null
        if (hostPart.contains('@') || hostPart.contains(':') || hostPart.contains('?') || hostPart.contains('#')) return null
        val host = hostPart.lowercase().trimEnd('.')
        if (host.isEmpty() || host.contains("..")) return null
        if (host.length > 253) return null
        if (ipv4Pattern.matches(host)) return null
        if (!host.contains('.') && host != "localhost") return null
        if (host == "localhost") return null
        if (!hostPattern.matches(host)) return null
        return host
    }

    /** Validates and normalises a user-supplied mirror host. */
    fun validateCustomHost(raw: String?): AppResult<String> {
        val host = normalizeHostInput(raw)
            ?: return AppResult.Failure(
                com.qgming.zlib.core.common.AppError.Parse(appText(TextR.string.text_invalid_domain_use_an_https_hostname_without_a_port_path_or_ip_address)),
            )
        if (isBuiltIn(host) || isCommunityMirror(host)) {
            return AppResult.Failure(
                com.qgming.zlib.core.common.AppError.Parse(appText(TextR.string.text_this_domain_is_built_in_and_does_not_need_to_be_added)),
            )
        }
        return AppResult.Success(host)
    }
}
