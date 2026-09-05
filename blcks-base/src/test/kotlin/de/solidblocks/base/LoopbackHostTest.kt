package de.solidblocks.base

import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import org.junit.jupiter.api.Test

class LoopbackHostTest {
    @Test
    fun `the address that replaces a loopback host is not itself loopback`() {
        primaryIpAddress() shouldNotBe "127.0.0.1"
    }

    @Test
    fun `localhost and the loopback literals name this machine`() {
        "localhost".isLoopbackHost() shouldBe true
        "LOCALHOST".isLoopbackHost() shouldBe true
        "127.0.0.1".isLoopbackHost() shouldBe true
        "127.0.1.5".isLoopbackHost() shouldBe true
        "[::1]".isLoopbackHost() shouldBe true
    }

    @Test
    fun `a routable host is not this machine`() {
        "api.example.com".isLoopbackHost() shouldBe false
        "192.168.122.1".isLoopbackHost() shouldBe false
        // a name nothing resolves is still not loopback, and asking a name server for it is what
        // this must not do while the application starts
        "api.nonexistent.invalid".isLoopbackHost() shouldBe false
    }

    @Test
    fun `a loopback authority keeps its port and loses its host`() {
        "localhost:8080".replaceLoopbackAuthority() shouldBe "${primaryIpAddress()}:8080"
        "127.0.0.1:8080".replaceLoopbackAuthority() shouldBe "${primaryIpAddress()}:8080"
        "[::1]:8080".replaceLoopbackAuthority() shouldBe "${primaryIpAddress()}:8080"
    }

    @Test
    fun `an authority without a port is replaced without one`() {
        "localhost".replaceLoopbackAuthority() shouldBe primaryIpAddress()
    }

    @Test
    fun `an authority that is not loopback is passed on as it is`() {
        "api.example.com".replaceLoopbackAuthority() shouldBe "api.example.com"
        "192.168.122.1:41234".replaceLoopbackAuthority() shouldBe "192.168.122.1:41234"
        // a bare ipv6 literal carries no port, so none of it is read as one
        "2001:db8::1".replaceLoopbackAuthority() shouldBe "2001:db8::1"
    }

    @Test
    fun `a loopback url keeps everything but its host`() {
        "http://localhost:9428/logs".replaceLoopbackUrlHost() shouldBe "http://${primaryIpAddress()}:9428/logs"
    }

    @Test
    fun `a url that is not loopback is passed on as it is`() {
        "https://logs.example.com:9428".replaceLoopbackUrlHost() shouldBe "https://logs.example.com:9428"
    }
}
