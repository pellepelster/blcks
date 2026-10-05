package de.solidblocks.provisioner.libvirt

import org.junit.jupiter.api.extension.AfterEachCallback
import org.junit.jupiter.api.extension.ExtensionContext

class LibvirtCleanupExtension : AfterEachCallback {
    private val wrapper = LibvirtWrapper()

    override fun afterEach(context: ExtensionContext) {
        wrapper.list().forEach { wrapper.destroy(it) }
    }
}
