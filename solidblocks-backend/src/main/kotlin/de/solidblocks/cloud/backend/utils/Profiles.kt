package de.solidblocks.cloud.backend.utils

import org.springframework.core.env.Environment
import org.springframework.core.env.Profiles

/**
 * The `openapi` profile boots the app purely to dump the OpenAPI spec, with no
 * database/Liquibase available. Startup hooks that touch the database or scheduler
 * must skip themselves when this is active.
 */
fun Environment.isOpenApiProfile() = acceptsProfiles(Profiles.of("openapi"))
