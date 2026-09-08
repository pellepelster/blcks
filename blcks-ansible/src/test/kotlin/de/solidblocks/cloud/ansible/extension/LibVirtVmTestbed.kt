package de.solidblocks.cloud.ansible.extension

import de.solidblocks.cloud.ansible.generateTestId
import de.solidblocks.provisioner.libvirt.LibvirtWrapper
import de.solidblocks.ssh.SSHKeyUtils
import io.github.oshai.kotlinlogging.KotlinLogging

class LibVirtVmTestbed {
    private val logger = KotlinLogging.logger {}

    private val vms = mutableListOf<LibvirtWrapper.LibVirtVm>()

    val libVirtWrapper = LibvirtWrapper()

    fun createVM(
        image: String? = null,
        dataDisk: Int? = null,
    ): LibvirtWrapper.LibVirtVm {
        val vmName = "test-${generateTestId(length = 12)}"
        logger.info { "creating vm '$vmName'" }
        return createVm(vmName, image, dataDisk).also {
            logger.info { "created vm '${it.name}' (${it.ip})" }
            this.vms.add(it)
        }
    }

    fun reboot(vm: LibvirtWrapper.LibVirtVm): LibvirtWrapper.LibVirtVm {
        logger.info { "rebooting vm '${vm.name}' (${vm.ip})" }
        return libVirtWrapper.reboot(vm).also {
            logger.info { "rebooted vm '${it.name}' (${it.ip})" }
        }
    }

    /**
     * Destroys [vm] and provisions a fresh VM under the same name, simulating a
     * replacement host: the new VM has its own disk and SSH key, so anything to
     * be recovered has to come from an external source (e.g. an S3 backup).
     */
    fun recreate(vm: LibvirtWrapper.LibVirtVm): LibvirtWrapper.LibVirtVm {
        logger.info { "recreating vm '${vm.name}' (${vm.ip})" }
        libVirtWrapper.destroy(vm.name)
        vms.remove(vm)
        return createVm(vm.name).also {
            logger.info { "recreated vm '${it.name}' (${it.ip})" }
            vms.add(it)
        }
    }

    private fun createVm(
        name: String,
        image: String? = null,
        dataDisk: Int? = null,
    ): LibvirtWrapper.LibVirtVm {
        // ed25519, as ServerService mints for a real machine. The type matters to a client:
        // SSHClient offers the host key algorithms that go with the key it holds, so an rsa key
        // here could not be answered by the ed25519 host identity below.
        val sshKey = SSHKeyUtils.ED25519.generate()
        // The identity the domain is given at creation, as a real machine gets one: what
        // connects to it afterwards pins this rather than trusting whatever answers.
        val sshHostKey = SSHKeyUtils.ED25519.generate()
        return libVirtWrapper.create(
            name,
            sshPrivateKey = SSHKeyUtils.privateKeyToOpenSsh(sshKey.private),
            sshPublicKey = SSHKeyUtils.publicKeyToOpenSSH(sshKey.public),
            sshHostPrivateKey = SSHKeyUtils.privateKeyToOpenSsh(sshHostKey.private),
            sshHostPublicKey = SSHKeyUtils.publicKeyToOpenSSH(sshHostKey.public),
            image = image ?: LibvirtWrapper.DEFAULT_IMAGE,
            dataDisk = dataDisk,
        )
    }

    fun destroyAll() {
        vms.forEach {
            logger.info { "destroying vm '${it.name}' (${it.ip})" }
            libVirtWrapper.destroy(it.name)
            logger.info { "destroyed vm '${it.name}' (${it.ip})" }
        }
        vms.clear()
    }
}
