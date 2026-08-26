package de.solidblocks.victorialogs

import de.solidblocks.base.primaryIpAddress
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import org.junit.jupiter.api.Test

class VictoriaLogsPropertiesTest {
    private fun properties(
        url: String,
        ingestUrl: String = "",
    ) = VictoriaLogsProperties(url = url, username = "controller", password = "", ingestUrl = ingestUrl)

    @Test
    fun `a routable url is what the machine is told`() {
        properties("https://logs.example.com:9428").effectiveIngestUrl shouldBe "https://logs.example.com:9428"
    }

    @Test
    fun `a loopback url is replaced by the address another machine reaches this one at`() {
        val ingest = properties("http://localhost:9428").effectiveIngestUrl

        // the port and scheme survive; only the host, which named this machine, is gone
        ingest shouldContain ":9428"
        ingest shouldContain "http://"
        ingest shouldNotContain "localhost"
        ingest shouldBe "http://${primaryIpAddress()}:9428"
    }

    @Test
    fun `a loopback address literal is replaced the same way`() {
        properties("http://127.0.0.1:9428").effectiveIngestUrl shouldBe "http://${primaryIpAddress()}:9428"
    }

    @Test
    fun `the path of a loopback url survives the replacement`() {
        properties("http://localhost:9428/logs").effectiveIngestUrl shouldBe "http://${primaryIpAddress()}:9428/logs"
    }

    @Test
    fun `an explicit ingest url wins over both`() {
        val properties = properties("http://localhost:9428", ingestUrl = "http://192.168.122.1:9428")

        properties.effectiveIngestUrl shouldBe "http://192.168.122.1:9428"
        // what the controller itself reads is untouched by it
        properties.url shouldBe "http://localhost:9428"
    }

    @Test
    fun `a blank ingest url counts as unset`() {
        properties("https://logs.example.com:9428", ingestUrl = "   ").effectiveIngestUrl shouldBe
            "https://logs.example.com:9428"
    }

    @Test
    fun `a hostname that is not loopback is never resolved away`() {
        // the deployed case: a name this test cannot resolve is still passed on as it is
        properties("https://logs.nonexistent.invalid:9428").effectiveIngestUrl shouldBe
            "https://logs.nonexistent.invalid:9428"
    }

    @Test
    fun `the replacement address is not itself loopback`() {
        primaryIpAddress() shouldNotBe "127.0.0.1"
    }

    @Test
    fun `a blank url is rejected`() {
        shouldThrow<IllegalArgumentException> { properties("") }
            .message shouldContain "victorialogs.url must not be blank"
    }
}
