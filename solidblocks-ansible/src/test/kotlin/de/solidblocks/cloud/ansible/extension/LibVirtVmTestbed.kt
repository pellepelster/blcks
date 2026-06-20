package de.solidblocks.cloud.ansible.extension

import de.solidblocks.cloud.ansible.generateTestId
import io.github.oshai.kotlinlogging.KotlinLogging

class LibVirtVmTestbed {
    private val logger = KotlinLogging.logger {}

    private val vms = mutableListOf<LibVirtWrapper.Vm>()

    val libVirtWrapper = LibVirtWrapper()

    fun createVM() =
        libVirtWrapper.create("test-${generateTestId(length = 12)}").also {
            logger.info { "created vm '${it.name}' (${it.ip})" }
            this.vms.add(it)
        }

    fun destroyAll() {
        vms.forEach {
            libVirtWrapper.destroy(it.name)
            logger.info { "destroyed vm '${it.name}' (${it.ip})" }
        }
    }
}
