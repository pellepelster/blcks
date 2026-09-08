package de.solidblocks.cloud.controller.service.model

import de.solidblocks.cloud.backend.metrics.MetricsRange

data class ServiceMetricsConfigResponse(
    val ranges: List<ServiceMetricsRangeResponse>,
    val charts: List<ServiceMetricsChartResponse>,
)

data class ServiceMetricsRangeResponse(
    val key: String,
    val label: String,
)

data class ServiceMetricsChartResponse(
    val id: String,
    val title: String,
    val unit: MetricsUnit,
    val style: MetricChartStyle,
)

fun metricsConfigResponse(
    ranges: List<MetricsRange>,
    charts: List<MetricChartDefinition>,
) = ServiceMetricsConfigResponse(
    ranges.map { ServiceMetricsRangeResponse(it.key, it.label) },
    charts.map { ServiceMetricsChartResponse(it.id, it.title, it.unit, it.style) },
)
