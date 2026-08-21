package de.solidblocks.cloud.ansible.extension

import de.solidblocks.provisioner.libvirt.LibvirtWrapper
import org.junit.jupiter.api.extension.AfterAllCallback
import org.junit.jupiter.api.extension.ExtensionContext
import org.junit.jupiter.api.extension.ParameterContext
import org.junit.jupiter.api.extension.ParameterResolver
import kotlin.jvm.java

class LibVirtVmExtension :
    AfterAllCallback,
    ParameterResolver {
    private val libVirtTestbed = LibVirtVmTestbed()

    override fun afterAll(context: ExtensionContext) {
        libVirtTestbed.destroyAll()
    }

    override fun supportsParameter(
        parameterContext: ParameterContext,
        extensionContext: ExtensionContext,
    ): Boolean =
        when (parameterContext.parameter.type) {
            LibVirtVmTestbed::class.java -> true
            LibvirtWrapper.LibVirtVm::class.java -> true
            else -> false
        }

    override fun resolveParameter(
        parameterContext: ParameterContext,
        extensionContext: ExtensionContext,
    ) = when (parameterContext.parameter.type) {
        LibVirtVmTestbed::class.java -> libVirtTestbed
        LibvirtWrapper.LibVirtVm::class.java -> libVirtTestbed.createVM()
        else -> null
    }
}
