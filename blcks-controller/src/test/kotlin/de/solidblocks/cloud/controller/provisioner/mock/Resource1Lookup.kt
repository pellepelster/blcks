package de.solidblocks.cloud.controller.provisioner.mock

import de.solidblocks.cloud.api.resources.BaseResourceLookup

class Resource1Lookup(
    name: String,
) : BaseResourceLookup<Resource1Runtime>(name, emptySet())
