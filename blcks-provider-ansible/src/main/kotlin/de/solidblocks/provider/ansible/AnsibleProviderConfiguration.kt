package de.solidblocks.provider.ansible

import de.solidblocks.cloud.ansible.Ansible
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.ComponentScan
import org.springframework.context.annotation.Configuration

@Configuration
@ComponentScan("de.solidblocks.provider.ansible")
open class AnsibleProviderConfiguration {
    @Bean
    open fun ansible() = Ansible()
}
