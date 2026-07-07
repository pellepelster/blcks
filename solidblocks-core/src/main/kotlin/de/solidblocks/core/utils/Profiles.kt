package de.solidblocks.core.utils

import org.springframework.core.env.Environment
import org.springframework.core.env.Profiles

fun Environment.isOpenApiProfile() = acceptsProfiles(Profiles.of("openapi"))
