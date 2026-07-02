package de.solidblocks.cloud.model

import de.solidblocks.cloud.model.ModelConstants.newResourceId

fun randomName(prefix: String = "a") = "$prefix-" + newResourceId()
