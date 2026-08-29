package de.solidblocks.cloud.controller.service.model

import de.solidblocks.base.entities.ServerResourceId

data class MetricsQueryContext(
    val server: ServerResourceId,
    val of: String,
    val window: String,
)

@Suppress("ktlint:standard:enum-entry-name-case")
enum class MetricsUnit {
    percent,
    bytes_per_second,
    count,
    per_second,
}

data class MetricChartDefinition(
    val id: String,
    val title: String,
    val unit: MetricsUnit,
    val lines: (MetricsQueryContext) -> List<MetricLineDefinition>,
)

data class MetricLineDefinition(
    val query: String,
    val name: String? = null,
    val label: String? = null,
)
