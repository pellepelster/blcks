package de.solidblocks.provisioner.ansible

import de.solidblocks.cloud.ansible.Ansible
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.ComponentScan
import org.springframework.context.annotation.Configuration

@Configuration
@ComponentScan("de.solidblocks.provisioner.ansible")
open class AnsibleProviderConfiguration {
    @Bean
    open fun ansible() = Ansible()
}
