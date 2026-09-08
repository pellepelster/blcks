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

    /** An amount of memory or storage as it stands, which the console renders as KB, MB or GB. */
    bytes,
    bytes_per_second,
    count,
    per_second,
    milliseconds_per_second,
}

@Suppress("ktlint:standard:enum-entry-name-case")
enum class MetricChartStyle {
    bar,
    line,

    /**
     * Lines filled to the one below, stacking into a total per bucket. For readings that are
     * parts of one whole - the modes a cpu spends its time in - where the height of the stack is
     * as much of the answer as any single line.
     */
    area,
}

data class MetricChartDefinition(
    val id: String,
    val title: String,
    val unit: MetricsUnit,
    val style: MetricChartStyle = MetricChartStyle.bar,
    val lines: (MetricsQueryContext) -> List<MetricLineDefinition>,
)

data class MetricLineDefinition(
    val query: String,
    val name: String? = null,
    val label: String? = null,
)
