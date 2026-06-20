package de.solidblocks.cloud.ansible.extension

import de.solidblocks.cloud.ansible.generateTestId
import io.github.oshai.kotlinlogging.KotlinLogging

class LibVirtVmTestbed {
    private val logger = KotlinLogging.logger {}

    private val vms = mutableListOf<LibVirtWrapper.LibVirtVm>()

    val libVirtWrapper = LibVirtWrapper()

    fun createVM(): LibVirtWrapper.LibVirtVm {
        val vmName = "test-${generateTestId(length = 12)}"
        logger.info { "creating vm '$vmName'" }
        return libVirtWrapper.create(vmName).also {
            logger.info { "created vm '${it.name}' (${it.ip})" }
            this.vms.add(it)
        }
    }

    fun reboot(vm: LibVirtWrapper.LibVirtVm): LibVirtWrapper.LibVirtVm {
        logger.info { "rebooting vm '${vm.name}' (${vm.ip})" }
        return libVirtWrapper.reboot(vm).also {
            logger.info { "rebooted vm '${it.name}' (${it.ip})" }
        }
    }

    fun destroyAll() {
        vms.forEach {
            logger.info { "destroying vm '${it.name}' (${it.ip})" }
            libVirtWrapper.destroy(it.name)
            logger.info { "destroyed vm '${it.name}' (${it.ip})" }
        }
    }
}
