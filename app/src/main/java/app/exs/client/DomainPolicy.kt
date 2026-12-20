package app.exs.client

import java.net.URI

object DomainPolicy {
    private const val SITE_HOST = "ex-fs.net"

    private val blockedSuffixes = setOf(
        "777ua.com.ua",
        "gpartone.com",
        "realanduse.com",
        "deltarockme.com",
        "beesratyou.com",
        "tallertorn.com",
        "agl007.site",
        "onelink.me",
        "miceonme.com",
        "myangular.life",
        "counter.yadro.ru",
        "traffer.net",
        "traffer.biz",
        "trvid1.cc",
        "huffson-delivery.com",
        "hg-delivery.b-cdn.net",
    )

    fun isAllowedTopLevel(url: String): Boolean {
        val uri = runCatching { URI(url) }.getOrNull() ?: return false
        if (uri.scheme != "https" || uri.userInfo != null || uri.port !in setOf(-1, 443)) return false
        val host = uri.host?.lowercase()?.trimEnd('.') ?: return false
        return host == SITE_HOST || host == "www.$SITE_HOST"
    }

    fun isBlockedResource(url: String): Boolean {
        val host = runCatching { URI(url).host?.lowercase()?.trimEnd('.') }.getOrNull()
            ?: return false
        return blockedSuffixes.any { host == it || host.endsWith(".$it") }
    }
}
