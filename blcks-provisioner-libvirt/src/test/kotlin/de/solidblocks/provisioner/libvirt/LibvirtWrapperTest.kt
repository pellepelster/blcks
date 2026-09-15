package de.solidblocks.provisioner.libvirt

import com.sun.net.httpserver.HttpServer
import de.solidblocks.utils.CommandExecutor
import de.solidblocks.utils.ProcessResult
import io.kotest.assertions.assertSoftly
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.net.InetSocketAddress
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions

private const val PRIVATE_KEY = "-----BEGIN OPENSSH PRIVATE KEY-----\nprivate\n-----END OPENSSH PRIVATE KEY-----"
private const val PUBLIC_KEY = "ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIPublicKey test@blcks"
private const val HOST_PRIVATE_KEY = "-----BEGIN OPENSSH PRIVATE KEY-----\nhost\n-----END OPENSSH PRIVATE KEY-----"
private const val HOST_PUBLIC_KEY = "ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIHostKey some-vm"

/** [HOST_PUBLIC_KEY] as a `known_hosts` entry carries the key alone, without its comment. */
private const val HOST_PUBLIC_KEY_LINE = "ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIHostKey"

private val DOMINFO =
    """
    Id:             1
    Name:           some-vm
    UUID:           5e5cb1d0-9d31-4d8c-a26c-5c9d3ac4a1f2
    OS Type:        hvm
    State:          running
    CPU(s):         2
    Max memory:     2097152 KiB
    Used memory:    2097152 KiB
    """.trimIndent()

private val QEMU_IMG_INFO =
    """
    image: /tmp/libvirt/images/some-vm.qcow2
    file format: qcow2
    virtual size: 8 GiB (8589934592 bytes)
    disk size: 196 KiB
    """.trimIndent()

private fun domifaddr(ip: String) =
    """
     Name       MAC address          Protocol     Address
    -------------------------------------------------------------------------------
     vnet0      52:54:00:aa:bb:cc    ipv4         $ip/24
    """.trimIndent()

private fun ok(stdout: String = "") = ProcessResult(0, stdout, "")

private fun failed(stderr: String = "") = ProcessResult(1, "", stderr)

/** The `known_hosts` path an `ssh -o UserKnownHostsFile=<path>` invocation was given. */
private fun List<String>.knownHostsFile() = single { it.startsWith("UserKnownHostsFile=") }.substringAfter("=")

/** args of a `virsh -c <uri> <subcommand> …` invocation start at index 3. */
private fun List<String>.virshSubcommand(): String? = if (firstOrNull() == "virsh") getOrNull(3) else null

private class FakeCommandExecutor : CommandExecutor {
    data class Invocation(
        val command: List<String>,
        val directory: File?,
    )

    val invocations = mutableListOf<Invocation>()
    private val handlers = mutableListOf<Pair<(List<String>) -> Boolean, (Invocation) -> ProcessResult>>()

    fun on(
        predicate: (List<String>) -> Boolean,
        handler: (Invocation) -> ProcessResult,
    ) {
        handlers += predicate to handler
    }

    fun onVirsh(
        subcommand: String,
        handler: (Invocation) -> ProcessResult,
    ) = on({ it.virshSubcommand() == subcommand }, handler)

    fun virshSubcommands() = invocations.mapNotNull { it.command.virshSubcommand() }

    override fun execute(
        command: List<String>,
        directory: File?,
        timeoutSeconds: Long,
    ): ProcessResult {
        val invocation = Invocation(command, directory)
        invocations += invocation
        val handler =
            handlers.firstOrNull { it.first(command) }
                ?: throw AssertionError("no handler for command: ${command.joinToString(" ")}")
        return handler.second(invocation)
    }
}

class LibvirtWrapperTest {
    @TempDir
    lateinit var tempDir: File

    private val executor = FakeCommandExecutor()

    private val imagesDir by lazy { File(tempDir, "images") }

    private val wrapper by lazy { LibvirtWrapper(imagesDir, "test:///default", executor) }

    private fun baseImage() = File(tempDir, "base.qcow2").apply { writeText("qcow2") }

    @Test
    fun `create builds a seed iso, defines and starts the domain and waits for ssh`() {
        var defined = false
        var domainXml: String? = null
        var userData: String? = null
        var metaData: String? = null
        var sshKeyFileContent: String? = null
        var sshTarget: String? = null
        var sshCommand: List<String>? = null
        var knownHosts: String? = null

        executor.onVirsh("dominfo") { if (defined) ok(DOMINFO) else failed("domain not found") }
        executor.on({ it.take(2) == listOf("qemu-img", "create") }) { ok() }
        executor.on({ it.firstOrNull() == "genisoimage" }) { invocation ->
            userData = File(invocation.directory, "user-data").readText()
            metaData = File(invocation.directory, "meta-data").readText()
            ok()
        }
        executor.onVirsh("define") { invocation ->
            domainXml = File(invocation.command.last()).readText()
            defined = true
            ok()
        }
        executor.onVirsh("start") { ok() }
        executor.onVirsh("domifaddr") { ok(domifaddr("192.168.122.50")) }
        executor.on({ it.firstOrNull() == "ssh" }) { invocation ->
            sshKeyFileContent = File(invocation.command[2]).readText()
            sshTarget = invocation.command[invocation.command.size - 2]
            sshCommand = invocation.command
            // read while the wait is still running: the file goes with it
            knownHosts = File(invocation.command.knownHostsFile()).readText()
            ok()
        }

        val vm =
            wrapper.create(
                "some-vm",
                cpu = 2,
                memory = 2,
                disk = 8,
                sshPrivateKey = PRIVATE_KEY,
                sshPublicKey = PUBLIC_KEY,
                sshHostPrivateKey = HOST_PRIVATE_KEY,
                sshHostPublicKey = HOST_PUBLIC_KEY,
                image = baseImage().absolutePath,
            )

        assertSoftly {
            vm.name shouldBe "some-vm"
            vm.ip shouldBe "192.168.122.50"
            vm.user shouldBe "debian"
            vm.sshPrivateKey shouldBe PRIVATE_KEY

            Files.readString(vm.sshPrivateKeyFile) shouldBe PRIVATE_KEY + "\n"
            PosixFilePermissions.toString(Files.getPosixFilePermissions(vm.sshPrivateKeyFile)) shouldBe "rw-------"

            userData.shouldNotBeNull() shouldContain "- $PUBLIC_KEY"
            userData.shouldNotBeNull() shouldContain "hostname: some-vm"
            userData.shouldNotBeNull() shouldContain "name: debian"
            metaData.shouldNotBeNull() shouldContain "instance-id: some-vm"

            // the identity the domain is to answer with, installed on its first boot
            userData.shouldNotBeNull() shouldContain "ssh_deletekeys: true"
            userData.shouldNotBeNull() shouldContain "  ed25519_private: |\n    -----BEGIN OPENSSH PRIVATE KEY-----"
            userData.shouldNotBeNull() shouldContain "  ed25519_public: $HOST_PUBLIC_KEY"

            // and the same identity pinned by the wait, rather than whatever answers
            sshCommand.shouldNotBeNull() shouldContain "StrictHostKeyChecking=yes"
            sshCommand.shouldNotBeNull() shouldNotContain "StrictHostKeyChecking=no"
            // the key the wait was given, and no key an agent on the host offers
            sshCommand.shouldNotBeNull() shouldContain "IdentitiesOnly=yes"
            knownHosts shouldBe "192.168.122.50 $HOST_PUBLIC_KEY_LINE\n"

            val xml = domainXml.shouldNotBeNull()
            xml shouldContain "<os firmware='efi'>"
            xml shouldContain "<name>some-vm</name>"
            xml shouldContain "<memory unit='MiB'>2048</memory>"
            xml shouldContain "<vcpu placement='static'>2</vcpu>"
            xml shouldContain File(imagesDir, "some-vm.qcow2").absolutePath
            xml shouldContain File(imagesDir, "some-vm-seed.iso").absolutePath
            xml shouldContain "<source network='default'/>"

            sshKeyFileContent shouldBe PRIVATE_KEY + "\n"
            sshTarget shouldBe "debian@192.168.122.50"

            executor.virshSubcommands() shouldBe listOf("dominfo", "define", "start", "domifaddr")
        }

        val qemuImg = executor.invocations.map { it.command }.single { it.take(2) == listOf("qemu-img", "create") }
        qemuImg shouldContain baseImage().absolutePath
        qemuImg.last() shouldBe "8G"
    }

    @Test
    fun `create attaches a data disk when requested`() {
        var defined = false
        var domainXml: String? = null

        executor.onVirsh("dominfo") { if (defined) ok(DOMINFO) else failed("domain not found") }
        executor.on({ it.take(2) == listOf("qemu-img", "create") }) { ok() }
        executor.on({ it.firstOrNull() == "genisoimage" }) { ok() }
        executor.onVirsh("define") { invocation ->
            domainXml = File(invocation.command.last()).readText()
            defined = true
            ok()
        }
        executor.onVirsh("start") { ok() }
        executor.onVirsh("domifaddr") { ok(domifaddr("192.168.122.50")) }
        executor.on({ it.firstOrNull() == "ssh" }) { ok() }

        wrapper.create(
            "some-vm",
            dataDisk = 1,
            sshPrivateKey = PRIVATE_KEY,
            sshPublicKey = PUBLIC_KEY,
            sshHostPrivateKey = HOST_PRIVATE_KEY,
            sshHostPublicKey = HOST_PUBLIC_KEY,
            image = baseImage().absolutePath,
        )

        val dataDiskFile = File(imagesDir, "some-vm-data.qcow2")
        val xml = domainXml.shouldNotBeNull()
        xml shouldContain dataDiskFile.absolutePath
        xml shouldContain "<target dev='vdc' bus='virtio'/>"
        xml shouldContain "<serial>data</serial>"

        val qemuImgCreates = executor.invocations.map { it.command }.filter { it.take(2) == listOf("qemu-img", "create") }
        qemuImgCreates shouldHaveSize 2
        // the data disk is a fresh empty image, not an overlay of the base image
        val dataDiskCreate = qemuImgCreates.single { it.contains(dataDiskFile.absolutePath) }
        dataDiskCreate.last() shouldBe "1G"
        dataDiskCreate shouldNotContain "-b"
    }

    @Test
    fun `create keeps waiting when an ssh attempt runs out of its own time`() {
        var defined = false
        var sshAttempts = 0

        executor.onVirsh("dominfo") { if (defined) ok(DOMINFO) else failed("domain not found") }
        executor.on({ it.take(2) == listOf("qemu-img", "create") }) { ok() }
        executor.on({ it.firstOrNull() == "genisoimage" }) { ok() }
        executor.onVirsh("define") {
            defined = true
            ok()
        }
        executor.onVirsh("start") { ok() }
        executor.onVirsh("domifaddr") { ok(domifaddr("192.168.122.50")) }
        executor.on({ it.firstOrNull() == "ssh" }) { invocation ->
            sshAttempts++
            // what the runner raises when a command outlives its timeout: the machine answered
            // the connect and then left the attempt hanging
            if (sshAttempts == 1) error("`${invocation.command.joinToString(" ")}` timed out after 15s")
            ok()
        }

        val vm =
            wrapper.create(
                "some-vm",
                sshPrivateKey = PRIVATE_KEY,
                sshPublicKey = PUBLIC_KEY,
                sshHostPrivateKey = HOST_PRIVATE_KEY,
                sshHostPublicKey = HOST_PUBLIC_KEY,
                image = baseImage().absolutePath,
            )

        vm.ip shouldBe "192.168.122.50"
        sshAttempts shouldBe 2
    }

    @Test
    fun `create gives up when every ssh attempt runs out of its own time`() {
        var defined = false

        executor.onVirsh("dominfo") { if (defined) ok(DOMINFO) else failed("domain not found") }
        executor.on({ it.take(2) == listOf("qemu-img", "create") }) { ok() }
        executor.on({ it.firstOrNull() == "genisoimage" }) { ok() }
        executor.onVirsh("define") {
            defined = true
            ok()
        }
        executor.onVirsh("start") { ok() }
        executor.onVirsh("domifaddr") { ok(domifaddr("192.168.122.50")) }
        executor.onVirsh("destroy") { ok() }
        executor.onVirsh("undefine") { ok() }
        executor.on({ it.firstOrNull() == "ssh" }) { error("`ssh` timed out after 15s") }

        shouldThrow<IllegalStateException> {
            wrapper.create(
                "some-vm",
                sshPrivateKey = PRIVATE_KEY,
                sshPublicKey = PUBLIC_KEY,
                sshHostPrivateKey = HOST_PRIVATE_KEY,
                sshHostPublicKey = HOST_PUBLIC_KEY,
                image = baseImage().absolutePath,
                sshTimeoutSeconds = 3,
            )
        }.message shouldContain "timed out waiting for ssh login"
    }

    @Test
    fun `create fails when a domain with the same name already exists`() {
        executor.onVirsh("dominfo") { ok(DOMINFO) }

        shouldThrow<IllegalStateException> {
            wrapper.create(
                "some-vm",
                sshPrivateKey = PRIVATE_KEY,
                sshPublicKey = PUBLIC_KEY,
                sshHostPrivateKey = HOST_PRIVATE_KEY,
                sshHostPublicKey = HOST_PUBLIC_KEY,
            )
        }.message shouldContain "already exists"

        executor.invocations shouldHaveSize 1
    }

    @Test
    fun `create rejects an unknown image`() {
        executor.onVirsh("dominfo") { failed() }

        shouldThrow<IllegalStateException> {
            wrapper.create(
                "some-vm",
                sshPrivateKey = PRIVATE_KEY,
                sshPublicKey = PUBLIC_KEY,
                sshHostPrivateKey = HOST_PRIVATE_KEY,
                sshHostPublicKey = HOST_PUBLIC_KEY,
                image = "no-such-image",
            )
        }.message shouldContain "unknown image 'no-such-image'"
    }

    private fun <T> withImageServer(
        body: ByteArray,
        contentLength: Long = body.size.toLong(),
        block: (url: String) -> T,
    ): T {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/image.qcow2") { exchange ->
            exchange.sendResponseHeaders(200, contentLength)
            exchange.responseBody.write(body)
            exchange.close()
        }
        server.start()
        try {
            return block("http://127.0.0.1:${server.address.port}/image.qcow2")
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `create downloads and caches the base image from a url`() {
        executor.onVirsh("dominfo") { failed() }
        executor.on({ it.take(2) == listOf("qemu-img", "create") }) { failed("stop here") }

        withImageServer("qcow2 bytes".toByteArray()) { url ->
            // Fails at the overlay step on purpose; the download already happened by then.
            shouldThrow<IllegalStateException> {
                wrapper.create(
                    "some-vm",
                    sshPrivateKey = PRIVATE_KEY,
                    sshPublicKey = PUBLIC_KEY,
                    sshHostPrivateKey = HOST_PRIVATE_KEY,
                    sshHostPublicKey = HOST_PUBLIC_KEY,
                    image = url,
                )
            }
        }

        File(imagesDir, "base/image.qcow2").readText() shouldBe "qcow2 bytes"
    }

    @Test
    fun `create rejects a truncated base image download instead of caching it`() {
        executor.onVirsh("dominfo") { failed() }

        withImageServer("short".toByteArray(), contentLength = 1000) { url ->
            shouldThrow<Exception> {
                wrapper.create(
                    "some-vm",
                    sshPrivateKey = PRIVATE_KEY,
                    sshPublicKey = PUBLIC_KEY,
                    sshHostPrivateKey = HOST_PRIVATE_KEY,
                    sshHostPublicKey = HOST_PUBLIC_KEY,
                    image = url,
                )
            }
        }

        assertSoftly {
            File(imagesDir, "base/image.qcow2").exists() shouldBe false
            // no half-downloaded temp file is left behind either
            File(imagesDir, "base")
                .listFiles()
                .orEmpty()
                .toList()
                .shouldBeEmpty()
        }
    }

    @Test
    fun `create rolls back the domain and images when starting fails`() {
        var defined = false

        executor.onVirsh("dominfo") { if (defined) ok(DOMINFO) else failed() }
        executor.on({ it.take(2) == listOf("qemu-img", "create") }) { invocation ->
            File(invocation.command[invocation.command.size - 2]).writeText("overlay")
            ok()
        }
        executor.on({ it.firstOrNull() == "genisoimage" }) { invocation ->
            File(invocation.command[invocation.command.indexOf("-output") + 1]).writeText("seed")
            ok()
        }
        executor.onVirsh("define") {
            defined = true
            ok()
        }
        executor.onVirsh("start") { failed("boom") }
        executor.onVirsh("domstate") { ok("shut off\n") }
        executor.onVirsh("undefine") {
            defined = false
            ok()
        }

        val exception =
            shouldThrow<IllegalStateException> {
                wrapper.create(
                    "some-vm",
                    sshPrivateKey = PRIVATE_KEY,
                    sshPublicKey = PUBLIC_KEY,
                    sshHostPrivateKey = HOST_PRIVATE_KEY,
                    sshHostPublicKey = HOST_PUBLIC_KEY,
                    image = baseImage().absolutePath,
                )
            }

        assertSoftly {
            exception.message.shouldNotBeNull() shouldContain "failed (exit 1)"
            exception.message.shouldNotBeNull() shouldContain "boom"
            executor.virshSubcommands() shouldContain "undefine"
            File(imagesDir, "some-vm.qcow2").exists() shouldBe false
            File(imagesDir, "some-vm-seed.iso").exists() shouldBe false
        }
    }

    @Test
    fun `create gives up when the domain never answers with the pinned host key`() {
        var defined = false

        executor.onVirsh("dominfo") { if (defined) ok(DOMINFO) else failed() }
        executor.on({ it.take(2) == listOf("qemu-img", "create") }) { ok() }
        executor.on({ it.firstOrNull() == "genisoimage" }) { ok() }
        executor.onVirsh("define") {
            defined = true
            ok()
        }
        executor.onVirsh("start") { ok() }
        executor.onVirsh("domifaddr") { ok(domifaddr("192.168.122.50")) }
        // what ssh says when the key offered is not the key pinned for the host
        executor.on({ it.firstOrNull() == "ssh" }) { failed("Host key verification failed.") }
        executor.onVirsh("domstate") { ok("running\n") }
        executor.onVirsh("destroy") { ok() }
        executor.onVirsh("undefine") {
            defined = false
            ok()
        }

        val exception =
            shouldThrow<IllegalStateException> {
                wrapper.create(
                    "some-vm",
                    sshPrivateKey = PRIVATE_KEY,
                    sshPublicKey = PUBLIC_KEY,
                    sshHostPrivateKey = HOST_PRIVATE_KEY,
                    sshHostPublicKey = HOST_PUBLIC_KEY,
                    image = baseImage().absolutePath,
                    sshTimeoutSeconds = 1,
                )
            }

        assertSoftly {
            // the timeout says what ssh last refused with, so a mismatch is not read as a slow boot
            exception.message.shouldNotBeNull() shouldContain "timed out waiting for ssh login"
            exception.message.shouldNotBeNull() shouldContain "Host key verification failed."
            // and the half-created domain is rolled back as with any other failure
            executor.virshSubcommands() shouldContain "undefine"
        }
    }

    @Test
    fun `create destroys the started domain when no ip is obtained in time`() {
        var defined = false

        executor.onVirsh("dominfo") { if (defined) ok(DOMINFO) else failed() }
        executor.on({ it.take(2) == listOf("qemu-img", "create") }) { ok() }
        executor.on({ it.firstOrNull() == "genisoimage" }) { ok() }
        executor.onVirsh("define") {
            defined = true
            ok()
        }
        executor.onVirsh("start") { ok() }
        executor.onVirsh("domifaddr") { failed("no lease yet") }
        executor.onVirsh("domstate") { ok("running\n") }
        executor.onVirsh("destroy") { ok() }
        executor.onVirsh("undefine") {
            defined = false
            ok()
        }

        shouldThrow<IllegalStateException> {
            wrapper.create(
                "some-vm",
                sshPrivateKey = PRIVATE_KEY,
                sshPublicKey = PUBLIC_KEY,
                sshHostPrivateKey = HOST_PRIVATE_KEY,
                sshHostPublicKey = HOST_PUBLIC_KEY,
                image = baseImage().absolutePath,
                sshTimeoutSeconds = 1,
            )
        }.message shouldContain "timed out waiting for VM 'some-vm'"

        assertSoftly {
            executor.virshSubcommands() shouldContain "destroy"
            executor.virshSubcommands() shouldContain "undefine"
        }
    }

    @Test
    fun `reboot waits for a fresh ip and a working ssh login`() {
        var sshTarget: String? = null

        executor.onVirsh("reboot") { ok() }
        executor.onVirsh("domifaddr") { ok(domifaddr("192.168.122.51")) }
        executor.on({ it.firstOrNull() == "ssh" }) { invocation ->
            sshTarget = invocation.command[invocation.command.size - 2]
            ok()
        }

        val keyFile = Files.createTempFile(tempDir.toPath(), "key", "")
        val vm = LibvirtWrapper.LibVirtVm("some-vm", "192.168.122.50", "debian", PRIVATE_KEY, keyFile, HOST_PUBLIC_KEY)

        val rebooted = wrapper.reboot(vm, settleSeconds = 0)

        assertSoftly {
            rebooted.ip shouldBe "192.168.122.51"
            sshTarget shouldBe "debian@192.168.122.51"
        }
    }

    @Test
    fun `lookup returns null for an unknown domain`() {
        executor.onVirsh("dominfo") { failed("domain not found") }

        wrapper.lookup("some-vm").shouldBeNull()
    }

    @Test
    fun `lookup parses shape and ip of a running domain`() {
        executor.onVirsh("dominfo") { ok(DOMINFO) }
        executor.onVirsh("domstate") { ok("running\n") }
        executor.onVirsh("domifaddr") { ok(domifaddr("192.168.122.50")) }
        executor.on({ it.take(2) == listOf("qemu-img", "info") }) { ok(QEMU_IMG_INFO) }

        wrapper.lookup("some-vm") shouldBe
            LibvirtWrapper.LibVirtVmInfo(
                name = "some-vm",
                running = true,
                ip = "192.168.122.50",
                cpu = 2,
                memory = 2,
                disk = 8,
                hasDataDisk = false,
            )
    }

    @Test
    fun `lookup reports a stopped domain without an ip`() {
        executor.onVirsh("dominfo") { ok(DOMINFO) }
        executor.onVirsh("domstate") { ok("shut off\n") }
        executor.on({ it.take(2) == listOf("qemu-img", "info") }) { ok(QEMU_IMG_INFO) }

        val info = wrapper.lookup("some-vm").shouldNotBeNull()

        assertSoftly(info) {
            running shouldBe false
            ip.shouldBeNull()
        }
    }

    @Test
    fun `list returns trimmed domain names`() {
        executor.onVirsh("list") { ok(" vm-a \n vm-b\n\n") }

        wrapper.list() shouldBe listOf("vm-a", "vm-b")
    }

    @Test
    fun `destroy tolerates a missing domain`() {
        executor.onVirsh("dominfo") { failed("domain not found") }

        wrapper.destroy("some-vm")

        executor.invocations shouldHaveSize 1
    }

    @Test
    fun `destroy stops and undefines a running domain and removes its images`() {
        imagesDir.mkdirs()
        val overlay = File(imagesDir, "some-vm.qcow2").apply { writeText("overlay") }
        val seed = File(imagesDir, "some-vm-seed.iso").apply { writeText("seed") }

        executor.onVirsh("dominfo") { ok(DOMINFO) }
        executor.onVirsh("domstate") { ok("running\n") }
        executor.onVirsh("destroy") { ok() }
        executor.onVirsh("undefine") { ok() }

        wrapper.destroy("some-vm")

        assertSoftly {
            executor.virshSubcommands() shouldContain "destroy"
            executor.virshSubcommands() shouldContain "undefine"
            overlay.exists() shouldBe false
            seed.exists() shouldBe false
        }
    }
}
