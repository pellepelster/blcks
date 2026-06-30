package de.solidblocks.cloud.backend.provisioner

import de.solidblocks.cloud.model.entities.Entity

data class ProvisionerContext(
    val entity: Entity<*>,
)
