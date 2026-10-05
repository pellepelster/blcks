package de.solidblocks.cloud.controller.service.model

import de.solidblocks.cloud.api.health.HealthStatus

const val HEALTH_NOT_CHECKED = "not_checked"

fun reportedHealth(
    health: HealthStatus,
    checked: Boolean,
): String = if (checked) health.name else HEALTH_NOT_CHECKED
