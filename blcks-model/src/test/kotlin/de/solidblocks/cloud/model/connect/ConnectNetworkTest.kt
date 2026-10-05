package de.solidblocks.cloud.model.connect

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class ConnectNetworkTest {
    @Test
    fun `deviceAddress counts up through the last octet and then the third`() {
        ConnectNetwork.deviceAddress(2) shouldBe "10.190.0.2"
        ConnectNetwork.deviceAddress(255) shouldBe "10.190.0.255"
        ConnectNetwork.deviceAddress(256) shouldBe "10.190.1.0"
        ConnectNetwork.deviceAddress(513) shouldBe "10.190.2.1"
        ConnectNetwork.deviceAddress(ConnectNetwork.LAST_DEVICE_INDEX) shouldBe "10.190.255.254"
    }

    @Test
    fun `deviceAddress refuses the addresses that are not a device's`() {
        shouldThrow<IllegalArgumentException> { ConnectNetwork.deviceAddress(0) }
        shouldThrow<IllegalArgumentException> { ConnectNetwork.deviceAddress(1) }
        shouldThrow<IllegalArgumentException> { ConnectNetwork.deviceAddress(65535) }
    }

    @Test
    fun `deviceIndex reverses deviceAddress`() {
        listOf(2, 255, 256, 1000, ConnectNetwork.LAST_DEVICE_INDEX).forEach {
            ConnectNetwork.deviceIndex(ConnectNetwork.deviceAddress(it)) shouldBe it
        }
    }

    @Test
    fun `deviceIndex does not recognize an address of another network`() {
        ConnectNetwork.deviceIndex("10.0.0.2").shouldBeNull()
        ConnectNetwork.deviceIndex("192.168.1.1").shouldBeNull()
        ConnectNetwork.deviceIndex("not an address").shouldBeNull()
        ConnectNetwork.deviceIndex("10.190.0.2.3").shouldBeNull()
        ConnectNetwork.deviceIndex(ConnectNetwork.SERVER_ADDRESS).shouldBeNull()
    }

    @Test
    fun `nextFreeIndex starts at the first device address`() {
        ConnectNetwork.nextFreeIndex(emptyList()) shouldBe ConnectNetwork.FIRST_DEVICE_INDEX
    }

    @Test
    fun `nextFreeIndex takes the lowest gap so a freed address comes back into use`() {
        val taken = listOf("10.190.0.2", "10.190.0.4")

        ConnectNetwork.nextFreeIndex(taken) shouldBe 3
    }

    @Test
    fun `nextFreeIndex ignores addresses that are not of this network`() {
        ConnectNetwork.nextFreeIndex(listOf("192.168.0.2", "10.190.0.2")) shouldBe 3
    }

    @Test
    fun `the server has the same address in every tunnel`() {
        ConnectNetwork.SERVER_ADDRESS shouldBe "10.190.0.1"
    }
}
