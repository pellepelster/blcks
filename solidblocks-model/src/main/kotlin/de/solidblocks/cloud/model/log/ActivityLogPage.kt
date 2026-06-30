package de.solidblocks.cloud.model.log

/** A page of [ActivityLogEntity] entries together with the total number of matching rows. */
data class ActivityLogPage(
    val entries: List<ActivityLogEntity>,
    val total: Long,
    val page: Int,
    val pageSize: Int,
)
