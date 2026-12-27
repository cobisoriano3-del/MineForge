package com.example.network

import android.net.Uri
import android.webkit.WebResourceResponse
import java.io.ByteArrayInputStream
import java.util.Locale

object AdBlockFilter {

    // Core Bedrock sites, CDNs, and security checks must never be blocked.
    private val ALLOWLIST_SUFFIXES = arrayOf(
        "mcpedl.com",
        "curseforge.com",
        "forgecdn.net",
        "mediafilez.forgecdn.net",
        "overwolf.com",
        "cloudflare.com",
        "cloudflareinsights.com",
        "challenges.cloudflare.com",
        "hcaptcha.com",
        "recaptcha.net",
        "gstatic.com",
        "mediafire.com",
        "box.com",
        "github.com",
        "githubusercontent.com",
        "dropbox.com",
    )

    // High-signal ad networks, trackers, and popup hosts commonly encountered on addon sites.
    private val BLOCKED_HOST_SUFFIXES = hashSetOf(
        "doubleclick.net",
        "googlesyndication.com",
        "googleadservices.com",
        "googletagservices.com",
        "googletagmanager.com",
        "google-analytics.com",
        "adservice.google.com",
        "pagead2.googlesyndication.com",
        "tpc.googlesyndication.com",
        "ads.pubmatic.com",
        "pubmatic.com",
        "rubiconproject.com",
        "openx.net",
        "casalemedia.com",
        "criteo.com",
        "criteo.net",
        "taboola.com",
        "outbrain.com",
        "mgid.com",
        "revcontent.com",
        "zedo.com",
        "propellerads.com",
        "propellerclick.com",
        "popads.net",
        "popcash.net",
        "popunder.net",
        "exoclick.com",
        "exosrv.com",
        "trafficjunky.net",
        "juicyads.com",
        "clickadu.com",
        "adsterra.com",
        "highperformanceformat.com",
        "topcreativeformat.com",
        "effectivegatecpm.com",
        "profitabledisplaynetwork.com",
        "adnxs.com",
        "amazon-adsystem.com",
        "adsafeprotected.com",
        "moatads.com",
        "scorecardresearch.com",
        "quantserve.com",
        "serving-sys.com",
        "adform.net",
        "smartadserver.com",
        "bidswitch.net",
        "sharethrough.com",
        "33across.com",
        "lijit.com",
        "sovrn.com",
        "media.net",
        "aniview.com",
        "vidoomy.com",
        "playwire.com",
        "nitro.gg",
        "nitropay.com",
        "snigelweb.com",
        "freestar.com",
        "ezoic.net",
        "ezodn.com",
        "adpushup.com",
        "setupad.com",
        "monetizemore.com",
        "undertone.com",
        "kargo.com",
        "teads.tv",
        "yieldmo.com",
        "adcolony.com",
        "unityads.unity3d.com",
        "applovin.com",
        "vungle.com",
        "ironsrc.com",
        "inmobi.com",
        "branch.io",
        "hotjar.com",
        "clarity.ms",
        "facebook.net",
        "connect.facebook.net",
        "bat.bing.com",
        "ads.linkedin.com",
        "analytics.tiktok.com",
        "static.ads-twitter.com",
        "ads-twitter.com",
        "onclkds.com",
        "alwingulla.com",
        "pushame.com",
        "notix.io",
        "monetag.com",
    )

    private val BLOCKED_URL_FRAGMENTS = arrayOf(
        "/pagead/",
        "/adsbygoogle",
        "/popunder",
        "/adserver/",
        "doubleclick.net/",
    )

    fun shouldBlock(uri: Uri?): Boolean {
        val rawHost = uri?.host?.lowercase(Locale.US)?.trim('.') ?: return false
        if (rawHost.isBlank()) return false

        // Allow essential site & CDN domains first (allow specific Google static assets / captchas).
        if (matchesSuffix(rawHost, ALLOWLIST_SUFFIXES)) {
            val path = uri.encodedPath?.lowercase(Locale.US) ?: ""
            return path.contains("/pagead/") || path.contains("/adsbygoogle")
        }

        // Fast exact or parent-domain suffix match in HashSet.
        var candidate = rawHost
        while (candidate.isNotEmpty()) {
            if (candidate in BLOCKED_HOST_SUFFIXES) return true
            val nextDot = candidate.indexOf('.')
            if (nextDot < 0) break
            candidate = candidate.substring(nextDot + 1)
        }

        // Catch common ad-path signatures on unknown third-party trackers.
        val full = uri.toString().lowercase(Locale.US)
        return BLOCKED_URL_FRAGMENTS.any { full.contains(it) }
    }

    private fun matchesSuffix(host: String, suffixes: Array<String>): Boolean {
        return suffixes.any { suffix -> host == suffix || host.endsWith(".$suffix") }
    }

    fun emptyResponse(): WebResourceResponse = WebResourceResponse(
        "text/plain",
        "utf-8",
        ByteArrayInputStream(ByteArray(0)),
    )
}
