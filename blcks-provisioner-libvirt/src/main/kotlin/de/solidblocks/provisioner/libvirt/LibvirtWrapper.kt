package de.solidblocks.provisioner.libvirt

import de.solidblocks.ssh.SshHostKeys
import de.solidblocks.utils.CommandExecutor
import de.solidblocks.utils.ProcessCommandExecutor
import de.solidblocks.utils.ProcessResult
import org.springframework.stereotype.Component
import java.io.File
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.PosixFilePermissions
import kotlin.io.path.writeText

@Component
class LibvirtWrapper(
    private val imagesDir: File = File("/tmp/libvirt/images"),
    private val connectUri: String = "qemu:///system",
    private val executor: CommandExecutor = ProcessCommandExecutor(),
) {
    data class LibVirtVm(
        val name: String,
        val ip: String,
        val user: String,
        val sshPrivateKey: String,
        val sshPrivateKeyFile: Path,
        val sshHostPublicKey: String,
    )

    data class LibVirtVmInfo(
        val name: String,
        val running: Boolean,
        val ip: String?,
        val cpu: Int,
        val memory: Int,
        val disk: Int,
        val hasDataDisk: Boolean,
    )

    fun create(
        name: String,
        cpu: Int = 1,
        memory: Int = 1,
        disk: Int = 4,
        dataDisk: Int? = null,
        sshPrivateKey: String,
        sshPublicKey: String,
        sshHostPrivateKey: String,
        sshHostPublicKey: String,
        image: String = DEFAULT_IMAGE,
        user: String = DEFAULT_USER,
        network: String = "default",
        sshTimeoutSeconds: Long = DEFAULT_SSH_TIMEOUT_SECONDS,
    ): LibVirtVm {
        if (domainExists(name)) {
            error("a domain named '$name' already exists")
        }

        imagesDir.mkdirs()
        val base = ensureBaseImage(image)
        val overlay = File(imagesDir, "$name.qcow2")
        val seed = File(imagesDir, "$name-seed.iso")
        val dataDiskFile = dataDisk?.let { dataDiskFile(name) }
        val domainXml = Files.createTempFile("blcks-test-", ".xml").toFile()
        try {
            createOverlay(base, overlay, disk)
            dataDiskFile?.let { createDataDisk(it, dataDisk) }
            buildSeedIso(name, user, sshPublicKey, sshHostPrivateKey, sshHostPublicKey, seed)
            domainXml.writeText(renderDomainXml(name, memory * 1024, cpu, overlay, seed, network, dataDiskFile))
            virsh("define", domainXml.absolutePath)
            virsh("start", name)

            val keyFile = writePrivateKeyFile(sshPrivateKey)
            val ip = waitForIp(name, sshTimeoutSeconds)
            waitForSsh(ip, user, keyFile, sshHostPublicKey, sshTimeoutSeconds)
            return LibVirtVm(name, ip, user, sshPrivateKey, keyFile, sshHostPublicKey)
        } catch (throwable: Throwable) {
            safeCleanup(name, overlay, seed)
            throw throwable
        } finally {
            domainXml.delete()
        }
    }

    fun reboot(
        vm: LibVirtVm,
        settleSeconds: Long = REBOOT_SETTLE_SECONDS,
    ): LibVirtVm {
        virsh("reboot", vm.name)
        Thread.sleep(settleSeconds * 1000)
        val keyFile = if (Files.exists(vm.sshPrivateKeyFile)) vm.sshPrivateKeyFile else writePrivateKeyFile(vm.sshPrivateKey)
        val ip = waitForIp(vm.name, DEFAULT_SSH_TIMEOUT_SECONDS)
        waitForSsh(ip, vm.user, keyFile, vm.sshHostPublicKey, DEFAULT_SSH_TIMEOUT_SECONDS)
        return vm.copy(ip = ip, sshPrivateKeyFile = keyFile)
    }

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
            hasDataDisk = dataDiskFile(name).exists(),
        )
    }

    private fun dataDiskFile(name: String) = File(imagesDir, "$name-data.qcow2")

    private fun diskGib(name: String): Int {
        val out =
            exec(
                listOf("qemu-img", "info", "-U", File(imagesDir, "$name.qcow2").absolutePath),
                timeout = 30,
            ).stdout
        return (QEMU_VIRTUAL_SIZE_BYTES.find(out)!!.groupValues[1].toLong() / (1024L * 1024 * 1024)).toInt()
    }

    fun list(): List<String> =
        virsh("list", "--all", "--name", check = false)
            .stdout
            .lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() }

    fun destroy(name: String) {
        if (!domainExists(name)) return
        if (domainRunning(name)) virsh("destroy", name, check = false)
        virsh("undefine", name, "--nvram", check = false)
        File(imagesDir, "$name.qcow2").delete()
        File(imagesDir, "$name-seed.iso").delete()
        File(imagesDir, "$name-data.qcow2").delete()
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

        val tmp = Files.createTempFile(baseDir.toPath(), dest.name, ".tmp").toFile()
        try {
            val connection = URI(url).toURL().openConnection()
            val expectedBytes = connection.contentLengthLong
            val copiedBytes =
                connection.getInputStream().use { input ->
                    Files.copy(input, tmp.toPath(), StandardCopyOption.REPLACE_EXISTING)
                }
            if (expectedBytes >= 0 && copiedBytes != expectedBytes) {
                error("download of '$url' is incomplete ($copiedBytes of $expectedBytes bytes)")
            }
            Files.move(tmp.toPath(), dest.toPath(), StandardCopyOption.REPLACE_EXISTING)
        } finally {
            tmp.delete()
        }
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

    private fun createDataDisk(
        dataDisk: File,
        diskGib: Int,
    ) {
        exec(
            listOf("qemu-img", "create", "-f", "qcow2", dataDisk.absolutePath, "${diskGib}G"),
            timeout = 120,
        )
    }

    private fun buildSeedIso(
        name: String,
        user: String,
        sshKey: String,
        sshHostPrivateKey: String,
        sshHostPublicKey: String,
        seed: File,
    ) {
        val dir = Files.createTempDirectory("blcks-seed-").toFile()
        try {
            File(dir, "user-data").writeText(renderUserData(name, user, sshKey, sshHostPrivateKey, sshHostPublicKey))
            File(dir, "meta-data").writeText("instance-id: $name\nlocal-hostname: $name\n")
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

    private fun writePrivateKeyFile(privateKey: String): Path =
        Files
            .createTempFile(
                "blcks-ssh-",
                ".key",
                PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")),
            ).apply { writeText(if (privateKey.endsWith("\n")) privateKey else "$privateKey\n") }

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

    private fun waitForSsh(
        ip: String,
        user: String,
        keyFile: Path,
        sshHostPublicKey: String,
        timeoutSeconds: Long,
    ) {
        val knownHosts =
            Files
                .createTempFile("blcks-known-hosts-", "")
                .apply { writeText(SshHostKeys.knownHostsLine(ip, sshHostPublicKey)) }

        try {
            val deadline = System.nanoTime() + timeoutSeconds * 1_000_000_000
            var last: ProcessResult? = null
            var lastError: String? = null
            while (System.nanoTime() < deadline) {
                try {
                    last = authenticate(ip, user, keyFile, knownHosts, 22)
                    if (last.exitCode == 0) return
                } catch (exception: IllegalStateException) {
                    lastError = exception.message
                }
                Thread.sleep(2000)
            }
            error("timed out waiting for ssh login as '$user' on $ip: ${last?.stderr?.trim() ?: lastError}")
        } finally {
            Files.deleteIfExists(knownHosts)
        }
    }

    private fun authenticate(
        ip: String,
        user: String,
        keyFile: Path,
        knownHosts: Path,
        port: Int,
    ): ProcessResult =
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
                "IdentitiesOnly=yes",
                "-o",
                "StrictHostKeyChecking=yes",
                "-o",
                "UserKnownHostsFile=${knownHosts.toAbsolutePath()}",
                "-o",
                "ConnectTimeout=5",
                "$user@$ip",
                "true",
            ),
            timeout = 15,
            check = false,
        )

    private fun safeCleanup(
        name: String,
        overlay: File,
        seed: File,
    ) {
        runCatching {
            if (domainExists(name)) {
                if (domainRunning(name)) virsh("destroy", name, check = false)
                virsh("undefine", name, "--nvram", check = false)
            }
        }
        overlay.delete()
        seed.delete()
        File(imagesDir, "$name-data.qcow2").delete()
    }

    private fun domainExists(name: String): Boolean = virsh("dominfo", name, check = false).exitCode == 0

    private fun domainRunning(name: String): Boolean = virsh("domstate", name, check = false).stdout.trim() == "running"

    private fun renderUserData(
        name: String,
        user: String,
        sshKey: String,
        sshHostPrivateKey: String,
        sshHostPublicKey: String,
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
        """.trimIndent() + "\n" + SshHostKeys.cloudConfigFragment(sshHostPrivateKey, sshHostPublicKey)

    private fun renderDomainXml(
        name: String,
        memoryMib: Int,
        vcpus: Int,
        disk: File,
        seed: File,
        network: String,
        dataDisk: File? = null,
    ): String =
        """
        <domain type='kvm'>
          <name>$name</name>
          <memory unit='MiB'>$memoryMib</memory>
          <currentMemory unit='MiB'>$memoryMib</currentMemory>
          <vcpu placement='static'>$vcpus</vcpu>
          <os firmware='efi'>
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
            </disk>${dataDiskXml(dataDisk)}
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

    private fun dataDiskXml(dataDisk: File?): String =
        if (dataDisk == null) {
            ""
        } else {
            "\n" +
                """
                <disk type='file' device='disk'>
                  <driver name='qemu' type='qcow2'/>
                  <source file='${dataDisk.absolutePath}'/>
                  <target dev='vdc' bus='virtio'/>
                  <serial>$DATA_DISK_SERIAL</serial>
                </disk>
                """.trimIndent().prependIndent("            ")
        }

    private fun virsh(
        vararg args: String,
        check: Boolean = true,
        timeout: Long = 60,
    ): ProcessResult = exec(listOf("virsh", "-c", connectUri) + args, timeout = timeout, check = check)

    private fun exec(
        command: List<String>,
        directory: File? = null,
        timeout: Long,
        check: Boolean = true,
    ): ProcessResult {
        val result = executor.execute(command, directory, timeout)
        if (check && result.exitCode != 0) {
            error(
                "`${command.joinToString(" ")}` failed (exit ${result.exitCode})\nstdout:\n${result.stdout}\nstderr:\n${result.stderr}",
            )
        }
        return result
    }

    companion object {
        const val DEFAULT_IMAGE = "debian-13"
        const val DEFAULT_USER = "debian"

        private const val DATA_DISK_SERIAL = "data"

        const val DATA_DISK_DEVICE = "/dev/disk/by-id/virtio-$DATA_DISK_SERIAL"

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
    }
}

private fun expandHome(path: String): String = if (path.startsWith("~")) System.getProperty("user.home") + path.substring(1) else path
