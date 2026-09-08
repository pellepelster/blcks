package de.solidblocks.provisioner.libvirt

import org.junit.jupiter.api.extension.AfterEachCallback
import org.junit.jupiter.api.extension.ExtensionContext

/**
 * Destroys every libvirt domain after each test so integration tests don't leak VMs.
 * Register with `@ExtendWith(LibvirtCleanupExtension::class)`.
 */
class LibvirtCleanupExtension : AfterEachCallback {
    private val wrapper = LibvirtWrapper()

    override fun afterEach(context: ExtensionContext) {
        wrapper.list().forEach { wrapper.destroy(it) }
    }
}
