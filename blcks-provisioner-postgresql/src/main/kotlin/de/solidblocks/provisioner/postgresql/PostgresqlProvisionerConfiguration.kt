package de.solidblocks.provisioner.postgresql

import org.springframework.context.annotation.ComponentScan
import org.springframework.context.annotation.Configuration

/**
 * The postgresql provisioners are beans rather than per-run objects: they hold no credential of
 * their own, everything they need arrives through the lookups on the resource.
 */
@Configuration
@ComponentScan("de.solidblocks.provisioner.postgresql")
open class PostgresqlProvisionerConfiguration
