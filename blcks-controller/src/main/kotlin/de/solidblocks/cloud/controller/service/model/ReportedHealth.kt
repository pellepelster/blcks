package de.solidblocks.cloud.controller.service.model

import de.solidblocks.cloud.api.health.HealthStatus

/**
 * What a health reading is called on the wire when the type has no health check.
 *
 * Not a [HealthStatus], because nothing is stored under this name. A type without a health check
 * job takes no reading, so the store holds no row, which reads back as [HealthStatus.unknown] - the
 * same value a check that ran and could not tell writes. A reader acts on the two differently, so
 * the responses tell them apart here.
 */
const val HEALTH_NOT_CHECKED = "not_checked"

/**
 * The health a response carries: the reading itself, or [HEALTH_NOT_CHECKED] where nothing ever
 * reads one. [checked] is `ServiceCapabilities.supportsHealthCheck` for the type that produced it.
 */
fun reportedHealth(
    health: HealthStatus,
    checked: Boolean,
): String = if (checked) health.name else HEALTH_NOT_CHECKED
