package de.solidblocks.cloud.model.network

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class PrivateNetworkTest {
    @Test
    fun `the subnet is clear of the gateway the provider keeps`() {
        // the first address of the network, 10.0.0.1, is the gateway, and the subnet starts above
        // it - thus no address inside the subnet is reserved
        PrivateNetwork.NETWORK shouldBe "10.0.0.0/16"
        PrivateNetwork.SUBNET shouldBe "10.0.1.0/24"
        PrivateNetwork.serverAddress(PrivateNetwork.FIRST_SERVER_INDEX) shouldBe "10.0.1.1"
    }

    @Test
    fun `serverAddress counts up through the last octet`() {
        PrivateNetwork.serverAddress(1) shouldBe "10.0.1.1"
        PrivateNetwork.serverAddress(42) shouldBe "10.0.1.42"
        PrivateNetwork.serverAddress(PrivateNetwork.LAST_SERVER_INDEX) shouldBe "10.0.1.254"
    }

    @Test
    fun `serverAddress refuses the addresses that are not a server's`() {
        // 0 is the network address of the subnet, and 255 is left alone
        shouldThrow<IllegalArgumentException> { PrivateNetwork.serverAddress(0) }
        shouldThrow<IllegalArgumentException> { PrivateNetwork.serverAddress(255) }
    }

    @Test
    fun `serverIndex reverses serverAddress`() {
        listOf(1, 2, 42, PrivateNetwork.LAST_SERVER_INDEX).forEach {
            PrivateNetwork.serverIndex(PrivateNetwork.serverAddress(it)) shouldBe it
        }
    }

    @Test
    fun `serverIndex does not recognize an address of another network`() {
        PrivateNetwork.serverIndex("10.0.2.1").shouldBeNull()
        PrivateNetwork.serverIndex("192.168.1.1").shouldBeNull()
        PrivateNetwork.serverIndex("not an address").shouldBeNull()
        // the network address of the subnet, and the one above the last server
        PrivateNetwork.serverIndex("10.0.1.0").shouldBeNull()
        PrivateNetwork.serverIndex("10.0.1.255").shouldBeNull()
    }

    @Test
    fun `an environment with no server yet gets the first address`() {
        PrivateNetwork.nextFreeAddress(emptyList()) shouldBe "10.0.1.1"
    }

    @Test
    fun `the lowest free address is taken, and a gap is filled`() {
        PrivateNetwork.nextFreeAddress(listOf("10.0.1.1")) shouldBe "10.0.1.2"
        PrivateNetwork.nextFreeAddress(listOf("10.0.1.1", "10.0.1.2")) shouldBe "10.0.1.3"
        // a destroyed server gave its address back, and the next server takes it again
        PrivateNetwork.nextFreeAddress(listOf("10.0.1.1", "10.0.1.3")) shouldBe "10.0.1.2"
    }

    @Test
    fun `an address of another network does not move the allocation`() {
        PrivateNetwork.nextFreeAddress(listOf("10.0.2.1", "192.168.1.1")) shouldBe "10.0.1.1"
    }

    @Test
    fun `a full subnet is refused`() {
        val everyAddress = (PrivateNetwork.FIRST_SERVER_INDEX..PrivateNetwork.LAST_SERVER_INDEX).map { PrivateNetwork.serverAddress(it) }

        shouldThrow<IllegalStateException> { PrivateNetwork.nextFreeAddress(everyAddress) }
    }
}
