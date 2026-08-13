package de.solidblocks.cloud.backend.metrics

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class UserAgentClassifierTest {
    private fun classify(userAgent: String) = UserAgentClassifier.classify(userAgent)

    @Test
    fun `every agent of a vendor lands in one group, whatever its product or version`() {
        // the case this exists for: two claude-code releases are one bucket
        classify("Claude-User (claude-code/2.1.227; +https://support.anthropic.com/)") shouldBe UserAgentGroup.ANTHROPIC
        classify("Claude-User (claude-code/2.1.228; +https://support.anthropic.com/)") shouldBe UserAgentGroup.ANTHROPIC
        classify(
            "Mozilla/5.0 AppleWebKit/537.36 (KHTML, like Gecko; compatible; ClaudeBot/1.0; +claudebot@anthropic.com)",
        ) shouldBe UserAgentGroup.ANTHROPIC
        classify(
            "Mozilla/5.0 AppleWebKit/537.36 (KHTML, like Gecko; compatible; Claude-SearchBot/1.0; " +
                "+searchbot@anthropic.com)",
        ) shouldBe UserAgentGroup.ANTHROPIC
    }

    @Test
    fun `a crawler wearing a browser string is counted as the crawler`() {
        // every one of these carries a full Chrome or Safari string; matching browsers
        // first would file them all under the browser they imitate
        classify(
            "Mozilla/5.0 (Linux; Android 6.0.1; Nexus 5X Build/MMB29P) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/151.0.7922.71 Mobile Safari/537.36 (compatible; Googlebot/2.1; +http://www.google.com/bot.html)",
        ) shouldBe UserAgentGroup.GOOGLE
        classify(
            "Mozilla/5.0 AppleWebKit/537.36 (KHTML, like Gecko; compatible; bingbot/2.0; " +
                "+http://www.bing.com/bingbot.htm) Chrome/136.0.0.0 Safari/537.36",
        ) shouldBe UserAgentGroup.BING
        classify(
            "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) " +
                "Version/17.4 Safari/605.1.15 (Applebot/0.1; +http://www.apple.com/go/applebot)",
        ) shouldBe UserAgentGroup.AMAZON
        classify(
            "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/147.0.0.0 Safari/537.36 CloudflareWebScanner/1.0",
        ) shouldBe UserAgentGroup.SECURITY_SCANNER
        classify(
            "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/131.0.0.0 Safari/537.36; compatible; OAI-SearchBot/1.0; +https://openai.com/searchbot",
        ) shouldBe UserAgentGroup.OPENAI
    }

    @Test
    fun `plain browsers are grouped by their engine, derivatives before the engine`() {
        classify(
            "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/145.0.0.0 Safari/537.36",
        ) shouldBe UserAgentGroup.CHROME
        // carries Chrome/ too, so it only reads as Edge because Edge is matched first
        classify(
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/147.0.0.0 Safari/537.36 Edg/147.0.0.0",
        ) shouldBe UserAgentGroup.EDGE
        classify(
            "Mozilla/5.0 (Linux; Android 14; SM-S901B) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/120.0.6099.280 Mobile Safari/537.36 OPR/80.4.4244.7786",
        ) shouldBe UserAgentGroup.OTHER_BROWSER
        classify("Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:140.0) Gecko/20100101 Firefox/140.0") shouldBe
            UserAgentGroup.FIREFOX
        classify(
            "Mozilla/5.0 (iPhone; CPU iPhone OS 18_4 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) " +
                "Version/18.4 Mobile/15E148 Safari/604.1",
        ) shouldBe UserAgentGroup.SAFARI
    }

    @Test
    fun `tools and libraries are told apart from the browsers`() {
        classify("curl/8.7.1") shouldBe UserAgentGroup.SDK
        classify("python-requests/2.32.5") shouldBe UserAgentGroup.SDK
        classify("okhttp/5.3.0") shouldBe UserAgentGroup.SDK
        classify(
            "aws-sdk-go-v2/1.41.6 ua/2.1 os/linux lang/go#1.26.3 md/GOOS#linux api/s3#1.97.3 ft/s3-transfer",
        ) shouldBe UserAgentGroup.SDK
    }

    @Test
    fun `scanners and exploit probes are separated from honest crawlers`() {
        classify("Mozilla/5.0 (compatible; CensysInspect/1.1; +https://about.censys.io/)") shouldBe
            UserAgentGroup.SECURITY_SCANNER
        classify("l9explore/1.2.2") shouldBe UserAgentGroup.SECURITY_SCANNER
        classify("cve-2026-63030/1.0") shouldBe UserAgentGroup.EXPLOIT
        classify("() { :;}; echo; echo GSCAN_SHK") shouldBe UserAgentGroup.EXPLOIT
        classify("wp2shell") shouldBe UserAgentGroup.EXPLOIT
        classify("Mozilla/5.0 (compatible; AhrefsBot/7.0; +http://ahrefs.com/robot/)") shouldBe
            UserAgentGroup.SEO_CRAWLER
        classify("Feedly/1.0 (+http://www.feedly.com/fetcher.html; 1 subscribers; )") shouldBe
            UserAgentGroup.FEED_READER
    }

    @Test
    fun `an agent no rule knows is grouped as other rather than guessed at`() {
        classify("ALittle Client") shouldBe UserAgentGroup.OTHER
        classify("twitter-reader-paper-resolver") shouldBe UserAgentGroup.OTHER
        classify("") shouldBe UserAgentGroup.OTHER
    }
}
