package com.manikantlab.openweb.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure JVM unit tests for the locked-on URL, SSRF, whitelist and filter/blocklist gates. */
class SecurityTest {

    @Test
    fun ssrfShieldBlocksLoopbackLanMetadataAndIpv6Forms() {
        val blocked = listOf(
            "localhost",
            "api.localhost",
            "printer.local",
            "127.0.0.1",
            "127.1",
            "2130706433",
            "0x7f000001",
            "0177.0.0.1",
            "0x7f.0.0.1",
            "10.0.0.1",
            "172.16.0.1",
            "172.31.255.255",
            "192.168.1.1",
            "169.254.169.254",
            "100.64.0.1",
            "100.127.255.254",
            "0.0.0.0",
            "224.0.0.1",
            "metadata.google.internal",
            "metadata",
            "::1",
            "[::1]",
            "0:0:0:0:0:0:0:1",
            "::",
            "fc00::1",
            "fd12:3456::1",
            "fe80::1",
            "fe90::1",
            "fec0::1",
            "::ffff:127.0.0.1",
            "::ffff:192.168.1.5",
            "::ffff:7f00:1",
            "fe80::1%wlan0",
            "openweb.local",
            "openweb.local.",
            "127。0。0。1",
            "１２７.０.０.１",
            "ff02::1",
            "2001:db8::1",
            "64:ff9b::7f00:1",
            "2002:7f00:1::",
            "192.0.0.170",
            "192.0.2.1",
            "192.88.99.1",
            "198.18.0.1",
            "198.51.100.1",
            "203.0.113.5"
        )
        blocked.forEach { host ->
            assertTrue("Expected private/blocked host: $host", Security.isPrivateHost(host))
        }

        val public = listOf(
            "example.com",
            "fdroid.org",
            "fcbarcelona.com",
            "8.8.8.8",
            "1.1.1.1",
            "172.32.0.1",
            "100.128.0.1",
            "192.0.1.1",
            "198.20.0.1",
            "203.0.114.1",
            "2001:4860:4860::8888",
            "64:ff9b::808:808",
            "2002:808:808::1",
            "::ffff:8.8.8.8"
        )
        public.forEach { host ->
            assertFalse("Expected public/allowed host: $host", Security.isPrivateHost(host))
        }
    }

    @Test
    fun urlParserRejectsMalformedAuthoritiesAndDecodesHosts() {
        val valid = Security.parseUrlParts("https://user@LocalHost:08080/path?q=1")
        assertNotNull(valid)
        assertEquals("https", valid!!.scheme)
        assertEquals("localhost", valid.host)
        assertEquals(8080, valid.port)
        assertTrue(valid.explicitPort)
        assertTrue(valid.hasUserInfo)

        assertEquals("localhost", Security.parseUrlParts("https://%6cocalhost:443/")?.host)
        assertEquals("::1", Security.parseUrlParts("https://[::1]/")?.host)
        assertEquals(8080, Security.parseUrlParts("http://[::1]:8080/")?.port)
        assertEquals(8080, Security.parseUrlParts("http://[::1]:08080/")?.port)
        val ipv6UserInfo = Security.parseUrlParts("https://user@[::1]:443/")
        assertNotNull(ipv6UserInfo)
        assertTrue(ipv6UserInfo!!.hasUserInfo)
        assertEquals("::1", ipv6UserInfo.host)

        listOf(
            "https://",
            "https:///path",
            "https://example.com:0/",
            "https://example.com:99999/",
            "https://example.com:abc/",
            "https://example.com:80:90/",
            "https://example.com\\@evil.com/",
            "https://exa mple.com/",
            "https://%zz.example.com/",
            "https://example.com%2f.evil.com/",
            "https://exa%00mple.com/"
        ).forEach { url ->
            assertNull("Expected malformed URL to fail closed: $url", Security.parseUrlParts(url))
        }
    }

    @Test
    fun devWhitelistEntriesCanonicalizeAndValidateStrictly() {
        assertEquals("localhost:8080", Security.normalizeDevWhitelistEntry("  LOCALHOST:08080  "))
        assertEquals("127.0.0.1:3000", Security.normalizeDevWhitelistEntry("127.0.0.1:3000"))
        assertEquals("localhost:80", Security.normalizeDevWhitelistEntry("localhost:00080"))
        assertTrue(Security.isValidDevWhitelistEntry("localhost:6080"))
        assertTrue(Security.isValidDevWhitelistEntry("127.0.0.1:65535"))

        listOf(
            "localhost",
            "localhost:0",
            "localhost:65536",
            "localhost:abc",
            "localhost.evil.com:8080",
            "192.168.1.1:8080",
            "example.com:80",
            "::1:8080",
            "user@localhost:8080"
        ).forEach { entry ->
            assertNull("Expected invalid whitelist entry: $entry", Security.normalizeDevWhitelistEntry(entry))
            assertFalse("Expected invalid whitelist entry: $entry", Security.isValidDevWhitelistEntry(entry))
        }
    }

    @Test
    fun devWhitelistMatchesOnlyExactLoopbackHostAndPort() {
        val whitelist = setOf("localhost:6080", "127.0.0.1:8080", "LOCALHOST:08080")

        assertTrue(Security.isDevAllowedParts(whitelist, "http://localhost:6080/"))
        assertTrue(Security.isDevAllowedParts(whitelist, "http://127.0.0.1:8080/"))
        assertTrue(Security.isDevAllowedParts(whitelist, "https://localhost:6080/"))
        assertTrue(Security.isDevAllowedParts(whitelist, "http://localhost:8080/path"))

        assertFalse(Security.isDevAllowedParts(whitelist, "http://localhost:6081/"))
        assertFalse(Security.isDevAllowedParts(whitelist, "http://localhost.evil.com:6080/"))
        assertFalse(Security.isDevAllowedParts(whitelist, "http://localhost:6080@evil.com/"))
        assertFalse(Security.isDevAllowedParts(whitelist, "http://user@localhost:6080/"))
        assertFalse(Security.isDevAllowedParts(whitelist, "http://192.168.1.1:6080/"))
        assertFalse(Security.isDevAllowedParts(whitelist, "http://localhost:99999/"))
        assertFalse(Security.isDevAllowedParts(whitelist, "http://localhost:0/"))
        assertFalse(Security.isDevAllowedParts(emptySet(), "http://localhost:6080/"))

        assertTrue(Security.isDevAllowedParts(setOf("localhost:80"), "http://localhost/"))
        assertTrue(Security.isDevAllowedParts(setOf("localhost:443"), "https://localhost/"))
        assertFalse(Security.isDevAllowedParts(setOf("localhost:80"), "https://localhost/"))
    }

    @Test
    fun httpsFirstAndSsrfShieldUtilityFunctions() {
        assertEquals("https://example.com/", Security.secureUrl(emptySet(), "http://example.com/"))
        assertEquals("https://example.com/", Security.secureUrl(emptySet(), "https://example.com/"))
        assertEquals("http://localhost:6080/", Security.secureUrl(setOf("localhost:6080"), "http://localhost:6080/"))
        assertEquals("https://127.0.0.1:8080/", Security.httpsUpgrade("HTTP://127.0.0.1:8080/"))
        assertEquals("https://example.com", Security.normalizeAddress("example.com"))
        assertEquals("https://example.com", Security.normalizeAddress("http://example.com"))
        assertEquals("https://127.0.0.1:8080", Security.normalizeAddress("127.0.0.1:8080"))
        assertTrue(Security.looksLikeUrl("127.0.0.1:8080"))
        assertTrue(Security.looksLikeUrl("localhost:6080/path"))
        assertTrue(Security.looksLikeUrl("https://example.com"))
        assertFalse(Security.looksLikeUrl("javascript:alert(1)"))
        assertFalse(Security.looksLikeUrl("just a search query"))

        val whitelist = setOf("localhost:6080")
        assertTrue(Security.passesSsrfShield(whitelist, "https://example.com/"))
        assertTrue(Security.passesSsrfShield(whitelist, "https://openweb.local/p/abc"))
        assertTrue(Security.passesSsrfShield(whitelist, "https://openweb.local:443/saved/x.html"))
        assertFalse(Security.passesSsrfShield(whitelist, "http://openweb.local/p/abc"))
        assertFalse(Security.passesSsrfShield(whitelist, "https://openweb.local:8443/p/abc"))
        assertFalse(Security.passesSsrfShield(whitelist, "https://openweb.local./p/abc"))
        assertFalse(Security.passesSsrfShield(whitelist, "https://evil.com@openweb.local/p/abc"))
        assertTrue(Security.passesSsrfShield(whitelist, "http://localhost:6080/"))
        assertFalse(Security.passesSsrfShield(whitelist, "http://localhost:6081/"))
        assertFalse(Security.passesSsrfShield(whitelist, "https://192.168.1.1/"))
        assertFalse(Security.passesSsrfShield(whitelist, "https://127。0。0。1/"))
        assertFalse(Security.passesSsrfShield(whitelist, "https://[ff02::1]/"))
        assertFalse(Security.passesSsrfShield(whitelist, "https://[64:ff9b::7f00:1]/"))
        assertFalse(Security.passesSsrfShield(whitelist, "https://[2002:7f00:1::]/"))
        assertTrue(Security.passesSsrfShield(whitelist, "https://[64:ff9b::808:808]/"))
        assertTrue(Security.passesSsrfShield(whitelist, "https://[2002:808:808::1]/"))
        assertFalse(Security.passesSsrfShield(whitelist, "https://"))
        assertFalse(Security.passesSsrfShield(whitelist, "javascript:alert(1)"))

        assertTrue(Security.isLocalPageUrl("https://openweb.local/p/abc"))
        assertTrue(Security.isLocalPageUrl("https://openweb.local:443/saved/x.html"))
        assertFalse(Security.isLocalPageUrl("http://openweb.local/p/abc"))
        assertFalse(Security.isLocalPageUrl("https://openweb.local@evil.com/p/abc"))
        assertFalse(Security.isLocalPageUrl("https://openweb.local./p/abc"))
        assertFalse(Security.isLocalPageUrl("https://openweb.local:8443/p/abc"))
        assertFalse(Security.isLocalPageUrl("https://openweb.local.evil.com/p/abc"))
    }

    @Test
    fun blocklistAssetParserHandlesEdgeCasesAndAlignedMatching() {
        val rules = listOf(
            "\uFEFF# comment",
            "",
            "doubleclick.net|AD",
            "  UPPER.Example.COM | AD ",
            "trailing.dot.org.|AD",
            "sub.domain.co.uk|ANALYTICS",
            "bad host.com|AD",
            ".leadingdot.com|AD",
            "double..dot.com|AD",
            "-bad.com|AD",
            "bad-.com|AD",
            "singlelabel|AD",
            "exa_mple.com|AD",
            "${"a".repeat(64)}.com|AD",
            "a.com#inline",
            "\uFEFFbomfirst.example.com|AD",
            "! EasyList comment",
            "[Adblock Plus 2.0]",
            "||easylist.example.com^",
            "||plain-easylist.example.org",
            "||options.example.net^\$third-party",
            "||path.example.net/ads.js",
            "@@||allowed.example.net^",
            "example.org##.ad",
            "plainhost.example.io\r"
        )
        val parsed = Security.parseBlocklistLines(rules.asSequence())
        assertEquals(
            setOf(
                "doubleclick.net",
                "upper.example.com",
                "trailing.dot.org",
                "sub.domain.co.uk",
                "a.com",
                "bomfirst.example.com",
                "easylist.example.com",
                "plain-easylist.example.org",
                "plainhost.example.io"
            ),
            parsed
        )

        val blocklist = setOf("doubleclick.net", "ads.example.com")
        assertTrue(Security.isBlocked("doubleclick.net", blocklist))
        assertTrue(Security.isBlocked("a.b.doubleclick.net", blocklist))
        assertTrue(Security.isBlocked("DOUBLECLICK.NET.", blocklist))
        assertTrue(Security.isBlocked("ads.example.com", blocklist))
        assertTrue(Security.isBlocked("www.ads.example.com", blocklist))
        assertFalse(Security.isBlocked("evil-doubleclick.net", blocklist))
        assertFalse(Security.isBlocked("doubleclick.net.evil.com", blocklist))
        assertFalse(Security.isBlocked("example.com", blocklist))
        assertFalse(Security.isBlocked("", blocklist))
    }

    @Test
    fun customFilterRulesHandleExceptionsLexingPathsAndRegex() {
        val domainRules = listOf(
            "! comment",
            "[Adblock Plus 2.0]",
            "||ads.example.com^"
        )
        assertTrue(Security.matchesCustomRules(domainRules, "https://ads.example.com/ad.js"))
        assertTrue(Security.matchesCustomRules(domainRules, "https://sub.ads.example.com/x"))
        assertFalse(Security.matchesCustomRules(domainRules, "https://notads.example.com/x"))
        assertFalse(Security.matchesCustomRules(domainRules, "https://example.com/x"))

        val exceptionAfterBlock = listOf(
            "||ads.example.com^",
            "@@||ads.example.com/allowed^"
        )
        assertTrue(Security.matchesCustomRules(exceptionAfterBlock, "https://ads.example.com/ad.js"))
        assertFalse(Security.matchesCustomRules(exceptionAfterBlock, "https://ads.example.com/allowed/x.js"))
        assertFalse(Security.matchesCustomRules(listOf("@@||safe.example.com^", "||safe.example.com^"), "https://safe.example.com/x"))

        val boundaryRules = listOf("||example.com^")
        assertTrue(Security.matchesCustomRules(boundaryRules, "https://example.com/"))
        assertTrue(Security.matchesCustomRules(boundaryRules, "https://a.example.com/"))
        assertFalse(Security.matchesCustomRules(boundaryRules, "https://notexample.com/"))
        assertFalse(Security.matchesCustomRules(boundaryRules, "https://example.com.evil.org/"))

        val pathRule = listOf("||cdn.example.com/lib/*.js")
        assertTrue(Security.matchesCustomRules(pathRule, "https://cdn.example.com/lib/app.js"))
        assertFalse(Security.matchesCustomRules(pathRule, "https://cdn.example.com/other.js"))

        assertTrue(Security.matchesCustomRules(listOf("||tracker.test^\$third-party"), "https://tracker.test/pixel"))
        assertTrue(Security.matchesCustomRules(listOf("/tracker.js"), "https://site.com/tracker.js?x=1"))
        assertTrue(Security.matchesCustomRules(listOf("|https://start.example.com/"), "https://start.example.com/path"))
        assertFalse(Security.matchesCustomRules(listOf("|https://start.example.com/"), "https://other.com/?u=https://start.example.com/"))
        assertTrue(Security.matchesCustomRules(listOf("|https://end.example.com/|"), "https://end.example.com/"))
        assertFalse(Security.matchesCustomRules(listOf("|https://end.example.com/|"), "https://end.example.com/more"))

        val regexRules = listOf("/banner\\d+/", "@@/banner-allowed/")
        assertTrue(Security.matchesCustomRules(regexRules, "https://site.com/banner12.js"))
        assertFalse(Security.matchesCustomRules(regexRules, "https://site.com/banner-allowed/1"))
        assertFalse(Security.matchesCustomRules(listOf("/[/"), "https://site.com/anything"))
        assertFalse(Security.matchesCustomRules(listOf("##.ad", "example.com##.ad"), "https://example.com/##.ad"))
        assertFalse(Security.matchesCustomRules(emptyList(), "https://example.com/"))

        // BOM/CRLF, regex options, cosmetic variants, badfilter and malformed rules.
        assertTrue(Security.matchesCustomRules(listOf("\uFEFF||bom.example.com^\r"), "https://sub.bom.example.com/a.js"))
        assertTrue(Security.matchesCustomRules(listOf("/banner\\d+/\$script"), "https://site.com/banner12.js"))
        assertFalse(
            Security.matchesCustomRules(
                listOf("/banner\\d+/\$script", "@@/banner-allowed/\$script"),
                "https://site.com/banner-allowed/1"
            )
        )
        assertFalse(Security.matchesCustomRules(listOf("example.com#?#div", "example.com#\$#div", "example.com#%#x"), "https://example.com/#?#div"))
        assertFalse(Security.matchesCustomRules(listOf("||badfilter.example.com^\$badfilter"), "https://badfilter.example.com/x"))
        assertFalse(Security.matchesCustomRules(listOf("||bad host^", "||", "@@", "/", "\$third-party"), "https://example.com/x"))
    }

    @Test
    fun localhostAllowEntryAndErrorCardActionAreStrict() {
        assertEquals("localhost:8080", Security.localhostWhitelistEntry("http://localhost:8080/app"))
        assertEquals("localhost:8443", Security.localhostWhitelistEntry("https://LOCALHOST:8443/"))
        assertEquals("127.0.0.1:3000", Security.localhostWhitelistEntry("http://127.0.0.1:3000/path?x=1"))
        assertEquals("127.0.0.1:4443", Security.localhostWhitelistEntry("https://127.0.0.1:4443"))

        listOf(
            "",
            "http://localhost/",
            "https://localhost/",
            "http://localhost:0/",
            "http://localhost:65536/",
            "http://localhost:99999/",
            "http://localhost:abc/",
            "http://localhost:8080@evil.example/",
            "http://user:pass@localhost:8080/",
            "localhost:8080",
            "http://localhost:8080.evil.example/",
            "http://sub.localhost:8080/",
            "http://127.0.0.2:8080/",
            "http://192.168.1.5:8080/",
            "http://10.0.0.1:8080/",
            "http://169.254.169.254:80/",
            "http://[::1]:8080/",
            "http://[::ffff:127.0.0.1]:8080/",
            "http://example.com:8080/",
            "ftp://localhost:21/",
            "javascript://localhost:8080/%0aalert(1)"
        ).forEach { url ->
            assertNull("Expected no allow-localhost action for: $url", Security.localhostWhitelistEntry(url))
        }

        val action = "href=\"https://openweb.local${LocalPages.ALLOW_LOCALHOST_PATH}\""
        val withAction = LocalPages.messagePage("Blocked", "Navigation blocked", "msg", "http://localhost:8080/", null, allowLocalhost = true)
        assertTrue(withAction.contains(action))
        assertTrue(withAction.contains("Allow localhost"))
        assertTrue(withAction.contains("http://localhost:8080/"))
        val withoutAction = LocalPages.messagePage("Blocked", "Navigation blocked", "msg", "http://192.168.1.5/", null, allowLocalhost = false)
        assertFalse(withoutAction.contains(LocalPages.ALLOW_LOCALHOST_PATH))
        assertFalse(withoutAction.contains("Allow localhost"))
    }

    @Test
    fun hostHelpersNormalizeConsistently() {
        assertEquals("example.com", Security.hostOf("https://www.Example.com./path"))
        assertEquals("sub.example.com", Security.hostOf("https://SUB.example.com/path"))
        assertEquals("www.example.com", Security.firstPartyHost("https://www.example.com/path"))
        assertEquals("", Security.hostOf("not a url"))
        assertTrue(Security.isPrivateUrl("https://127.0.0.1/"))
        assertTrue(Security.isPrivateUrl("https://[::1]/"))
        assertFalse(Security.isPrivateUrl("https://example.com/"))
        assertFalse(Security.isPrivateUrl("not a url"))
    }
}
