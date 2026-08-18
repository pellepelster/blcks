package de.solidblocks.cloud.model.log

data class ActivityLogPage(
    val entries: List<ActivityLogEntity>,
    val total: Long,
    val page: Int,
    val pageSize: Int,
)
