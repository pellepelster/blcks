package de.solidblocks.provider.libvirt

import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

@Configuration
open class LibvirtConfiguration {
    @Bean
    open fun libVirtWrapper() = LibVirtWrapper()

    @Bean
    open fun libvirtVmProvisioner(wrapper: LibVirtWrapper) = LibvirtVmProvisioner(wrapper)
}
