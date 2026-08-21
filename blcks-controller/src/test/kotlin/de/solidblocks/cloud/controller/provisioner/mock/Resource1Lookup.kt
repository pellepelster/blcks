package de.solidblocks.cloud.controller.provisioner.mock

import de.solidblocks.cloud.api.resources.InfrastructureResourceLookup

class Resource1Lookup(
    name: String,
) : InfrastructureResourceLookup<Resource1Runtime>(name, emptySet())
