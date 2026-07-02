package de.solidblocks.provider.libvirt

import de.solidblocks.ssh.SSHKeyUtils
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.concurrent.TimeUnit
import kotlin.io.path.writeText

class LibVirtWrapper(
    private val imagesDir: File = File("/tmp/libvirt/images"),
    private val connectUri: String = "qemu:///system",
) {
    data class LibVirtVm(
        val name: String,
        val ip: String,
        val user: String,
        val privateKey1: String,
        val privateKey2: Path,
    )

    data class LibVirtVmInfo(
        val name: String,
        val running: Boolean,
        val ip: String?,
        val cpu: Int,
        val memory: Int,
        val disk: Int,
    )

    fun create(
        name: String,
        cpu: Int = 1,
        memory: Int = 1,
        disk: Int = 4,
        image: String = DEFAULT_IMAGE,
        user: String = DEFAULT_USER,
        network: String = "default",
        sshTimeoutSeconds: Long = DEFAULT_SSH_TIMEOUT_SECONDS,
    ): LibVirtVm {
        if (domainExists(name)) {
            error("a domain named '$name' already exists")
        }
        val sshKey = SSHKeyUtils.RSA.generate()

        imagesDir.mkdirs()
        val base = ensureBaseImage(image)
        val overlay = File(imagesDir, "$name.qcow2")
        val seed = File(imagesDir, "$name-seed.iso")
        val domainXml = Files.createTempFile("blcks-test-", ".xml").toFile()
        try {
            createOverlay(base, overlay, disk)
            buildSeedIso(name, user, SSHKeyUtils.publicKeyToOpenSSH(sshKey.public), seed)
            domainXml.writeText(renderDomainXml(name, memory * 1024, cpu, overlay, seed, network))
            virsh("define", domainXml.absolutePath)
            virsh("start", name)

            val opensshKey = SSHKeyUtils.privateKeyToOpenSsh(sshKey.private)
            val opensshKeyFile =
                Files.createTempFile("ssh", "key").apply {
                    writeText(privateKeyToPkcs8Pem(sshKey.private))
                }

            val ip = waitForIp(name, sshTimeoutSeconds)
            waitForSsh(ip, user, opensshKeyFile, sshTimeoutSeconds)
            return LibVirtVm(name, ip, user, opensshKey, opensshKeyFile)
        } catch (throwable: Throwable) {
            // Roll back so a failed run leaves nothing half-created behind.
            safeCleanup(name, overlay, seed)
            throw throwable
        } finally {
            domainXml.delete()
        }
    }

    /** Reboots [vm] and blocks until it is SSH-reachable again, returning it with its refreshed ip. */
    fun reboot(vm: LibVirtVm): LibVirtVm {
        virsh("reboot", vm.name)
        // An in-guest ACPI reboot keeps the domain 'running', so give it a moment
        // to actually go down before a reachable ssh counts as "back up".
        Thread.sleep(REBOOT_SETTLE_SECONDS * 1000)
        val ip = waitForIp(vm.name, DEFAULT_SSH_TIMEOUT_SECONDS)
        waitForSsh(ip, vm.user, vm.privateKey2, DEFAULT_SSH_TIMEOUT_SECONDS)
        return vm.copy(ip = ip)
    }

    /** Reads the current state of a VM by name, or null when no such domain exists. */
    fun lookup(name: String): LibVirtVmInfo? {
        if (!domainExists(name)) return null
        val running = domainRunning(name)
        val dominfo = virsh("dominfo", name).stdout
        return LibVirtVmInfo(
            name = name,
            running = running,
            ip = if (running) lookupIp(name) else null,
            cpu = DOMINFO_CPUS.find(dominfo)!!.groupValues[1].toInt(),
            memory =
                DOMINFO_MAX_MEMORY_KIB
                    .find(dominfo)!!
                    .groupValues[1]
                    .toLong()
                    .let { (it / 1024 / 1024).toInt() },
            disk = diskGib(name),
        )
    }

    private fun diskGib(name: String): Int {
        // -U (force-share) lets us read the overlay while the running QEMU holds a write lock on it.
        val out =
            exec(
                listOf("qemu-img", "info", "-U", File(imagesDir, "$name.qcow2").absolutePath),
                timeout = 30,
            ).stdout
        return (QEMU_VIRTUAL_SIZE_BYTES.find(out)!!.groupValues[1].toLong() / (1024L * 1024 * 1024)).toInt()
    }

    /** Lists the names of all domains (running and stopped) known to the connection. */
    fun list(): List<String> =
        virsh("list", "--all", "--name", check = false)
            .stdout
            .lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() }

    /** Destroys a VM by name. A missing domain is tolerated so teardown is idempotent. */
    fun destroy(name: String) {
        if (!domainExists(name)) return
        if (domainRunning(name)) virsh("destroy", name, check = false)
        virsh("undefine", name, check = false)
        File(imagesDir, "$name.qcow2").delete()
        File(imagesDir, "$name-seed.iso").delete()
    }

    private fun ensureBaseImage(image: String): File {
        val local = File(expandHome(image))
        if (local.isFile) return local

        val url =
            when {
                image in IMAGES -> IMAGES.getValue(image)
                image.startsWith("http://") || image.startsWith("https://") -> image
                else -> error("unknown image '$image': use a known name (${IMAGES.keys.joinToString()}), a URL, or a local qcow2 path")
            }

        val baseDir = File(imagesDir, "base").apply { mkdirs() }
        val dest = File(baseDir, url.substringAfterLast('/'))
        if (dest.isFile) return dest

        val tmp = File(baseDir, "${dest.name}.tmp")
        URI(url).toURL().openStream().use { input ->
            Files.copy(input, tmp.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
        Files.move(tmp.toPath(), dest.toPath(), StandardCopyOption.REPLACE_EXISTING)
        return dest
    }

    private fun createOverlay(
        base: File,
        overlay: File,
        diskGib: Int,
    ) {
        exec(
            listOf(
                "qemu-img",
                "create",
                "-f",
                "qcow2",
                "-F",
                "qcow2",
                "-b",
                base.absolutePath,
                overlay.absolutePath,
                "${diskGib}G",
            ),
            timeout = 120,
        )
    }

    private fun buildSeedIso(
        name: String,
        user: String,
        sshKey: String,
        seed: File,
    ) {
        val dir = Files.createTempDirectory("blcks-seed-").toFile()
        try {
            File(dir, "user-data").writeText(renderUserData(name, user, sshKey))
            File(dir, "meta-data").writeText("instance-id: $name\nlocal-hostname: $name\n")
            // NoCloud seed: volume label 'cidata' with files user-data and meta-data
            // (joliet + rock ridge so the hyphenated names survive on the iso).
            exec(
                listOf(
                    "genisoimage",
                    "-quiet",
                    "-output",
                    seed.absolutePath,
                    "-volid",
                    "cidata",
                    "-joliet",
                    "-rock",
                    "user-data",
                    "meta-data",
                ),
                directory = dir,
                timeout = 60,
            )
        } finally {
            dir.deleteRecursively()
        }
    }

    private fun privateKeyToPkcs8Pem(key: java.security.PrivateKey): String {
        val base64 =
            java.util.Base64
                .getMimeEncoder(64, byteArrayOf('\n'.code.toByte()))
                .encodeToString(key.encoded)
        return "-----BEGIN PRIVATE KEY-----\n$base64\n-----END PRIVATE KEY-----\n"
    }

    private fun waitForIp(
        name: String,
        timeoutSeconds: Long,
    ): String {
        val deadline = System.nanoTime() + timeoutSeconds * 1_000_000_000
        while (System.nanoTime() < deadline) {
            lookupIp(name)?.let { return it }
            Thread.sleep(2000)
        }
        error("timed out waiting for VM '$name' to obtain an IP address")
    }

    private fun lookupIp(name: String): String? {
        val result = virsh("domifaddr", name, "--source", "lease", check = false)
        if (result.exitCode != 0) return null
        return IPV4_WITH_PREFIX.find(result.stdout)?.groupValues?.get(1)
    }

    // Waits until the VM not only has port 22 open but also accepts key-based
    // logins as [user]. cloud-init creates the user and installs the authorized
    // key after boot, so a reachable port alone doesn't mean ssh will
    // authenticate yet; clients connecting too early get "Permission denied".
    private fun waitForSsh(
        ip: String,
        user: String,
        keyFile: Path,
        timeoutSeconds: Long,
        port: Int = 22,
    ) {
        val deadline = System.nanoTime() + timeoutSeconds * 1_000_000_000
        while (System.nanoTime() < deadline) {
            try {
                Socket().use { it.connect(InetSocketAddress(ip, port), 5000) }
                if (canAuthenticate(ip, user, keyFile, port)) return
            } catch (_: java.io.IOException) {
                // not reachable yet
            }
            Thread.sleep(2000)
        }
        error("timed out waiting for ssh on $ip:$port")
    }

    private fun canAuthenticate(
        ip: String,
        user: String,
        keyFile: Path,
        port: Int,
    ): Boolean =
        exec(
            listOf(
                "ssh",
                "-i",
                keyFile.toAbsolutePath().toString(),
                "-p",
                "$port",
                "-o",
                "BatchMode=yes",
                "-o",
                "StrictHostKeyChecking=no",
                "-o",
                "UserKnownHostsFile=/dev/null",
                "-o",
                "ConnectTimeout=5",
                "$user@$ip",
                "true",
            ),
            timeout = 15,
            check = false,
        ).exitCode == 0

    private fun safeCleanup(
        name: String,
        overlay: File,
        seed: File,
    ) {
        runCatching {
            if (domainExists(name)) {
                if (domainRunning(name)) virsh("destroy", name, check = false)
                virsh("undefine", name, check = false)
            }
        }
        overlay.delete()
        seed.delete()
    }

    private fun domainExists(name: String): Boolean = virsh("dominfo", name, check = false).exitCode == 0

    private fun domainRunning(name: String): Boolean = virsh("domstate", name, check = false).stdout.trim() == "running"

    private fun renderUserData(
        name: String,
        user: String,
        sshKey: String,
    ): String =
        """
        #cloud-config
        hostname: $name
        users:
          - name: $user
            sudo: ALL=(ALL) NOPASSWD:ALL
            shell: /bin/bash
            ssh_authorized_keys:
              - $sshKey
        ssh_pwauth: false
        """.trimIndent() + "\n"

    private fun renderDomainXml(
        name: String,
        memoryMib: Int,
        vcpus: Int,
        disk: File,
        seed: File,
        network: String,
    ): String =
        """
        <domain type='kvm'>
          <name>$name</name>
          <memory unit='MiB'>$memoryMib</memory>
          <currentMemory unit='MiB'>$memoryMib</currentMemory>
          <vcpu placement='static'>$vcpus</vcpu>
          <os>
            <type arch='x86_64' machine='q35'>hvm</type>
            <boot dev='hd'/>
          </os>
          <features>
            <acpi/>
            <apic/>
          </features>
          <cpu mode='host-passthrough' check='none'/>
          <clock offset='utc'/>
          <on_poweroff>destroy</on_poweroff>
          <on_reboot>restart</on_reboot>
          <on_crash>destroy</on_crash>
          <devices>
            <disk type='file' device='disk'>
              <driver name='qemu' type='qcow2'/>
              <source file='${disk.absolutePath}'/>
              <target dev='vda' bus='virtio'/>
            </disk>
            <disk type='file' device='disk'>
              <driver name='qemu' type='raw'/>
              <source file='${seed.absolutePath}'/>
              <target dev='vdb' bus='virtio'/>
              <readonly/>
            </disk>
            <interface type='network'>
              <source network='$network'/>
              <model type='virtio'/>
            </interface>
            <serial type='pty'>
              <target type='isa-serial' port='0'/>
            </serial>
            <console type='pty'>
              <target type='serial' port='0'/>
            </console>
            <channel type='unix'>
              <source mode='bind'/>
              <target type='virtio' name='org.qemu.guest_agent.0'/>
            </channel>
            <rng model='virtio'>
              <backend model='random'>/dev/urandom</backend>
            </rng>
          </devices>
        </domain>
        """.trimIndent() + "\n"

    private fun virsh(
        vararg args: String,
        check: Boolean = true,
        timeout: Long = 60,
    ): CommandResult = exec(listOf("virsh", "-c", connectUri) + args, timeout = timeout, check = check)

    private data class CommandResult(
        val exitCode: Int,
        val stdout: String,
        val stderr: String,
    )

    private fun exec(
        command: List<String>,
        directory: File? = null,
        timeout: Long,
        check: Boolean = true,
    ): CommandResult {
        val process =
            ProcessBuilder(command)
                .also { builder -> directory?.let { builder.directory(it) } }
                .start()

        val stdout = process.inputStream.bufferedReader().readText()
        val stderr = process.errorStream.bufferedReader().readText()

        if (!process.waitFor(timeout, TimeUnit.SECONDS)) {
            process.destroyForcibly()
            error("`${command.joinToString(" ")}` timed out after ${timeout}s")
        }

        val result = CommandResult(process.exitValue(), stdout, stderr)
        if (check && result.exitCode != 0) {
            error("`${command.joinToString(" ")}` failed (exit ${result.exitCode})\nstdout:\n$stdout\nstderr:\n$stderr")
        }
        return result
    }

    companion object {
        const val DEFAULT_IMAGE = "debian-12"
        const val DEFAULT_USER = "debian"

        private const val DEFAULT_SSH_TIMEOUT_SECONDS = 180L
        private const val REBOOT_SETTLE_SECONDS = 5L
        private val IPV4_WITH_PREFIX = Regex("""(\d{1,3}(?:\.\d{1,3}){3})/\d+""")
        private val DOMINFO_CPUS = Regex("""CPU\(s\):\s+(\d+)""")
        private val DOMINFO_MAX_MEMORY_KIB = Regex("""Max memory:\s+(\d+)\s+KiB""")
        private val QEMU_VIRTUAL_SIZE_BYTES = Regex("""virtual size:.*?\((\d+) bytes\)""")
        private val IMAGES =
            mapOf(
                "debian-12" to "https://cloud.debian.org/images/cloud/bookworm/latest/debian-12-genericcloud-amd64.qcow2",
                "debian-13" to "https://cloud.debian.org/images/cloud/trixie/latest/debian-13-genericcloud-amd64.qcow2",
            )

        data class SSHKey(
            val privateKey: Path,
            val publicKey: Path,
        )
    }
}

private fun expandHome(path: String): String = if (path.startsWith("~")) System.getProperty("user.home") + path.substring(1) else path
