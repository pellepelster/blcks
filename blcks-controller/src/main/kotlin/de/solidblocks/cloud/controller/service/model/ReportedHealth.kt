package de.solidblocks.cloud.controller.service.model

import de.solidblocks.cloud.api.health.HealthStatus

/**
 * What a health reading is called on the wire when the type has no health check at all.
 *
 * Not a [HealthStatus]: nothing is ever stored under this name. A type that cannot say whether
 * what it deployed answers has no health check job, so no reading is ever taken and the store
 * holds no row - which reads back as [HealthStatus.unknown], the same value a check that ran and
 * could not tell writes. The two are different answers and a reader acts on them differently, so
 * the responses tell them apart here rather than leaving every console to work it out from the
 * type's capabilities.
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
