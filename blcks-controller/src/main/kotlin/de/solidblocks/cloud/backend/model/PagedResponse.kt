package de.solidblocks.cloud.backend.model

import de.solidblocks.cloud.model.Page

data class PagedResponse<T>(
    val items: List<T>,
    val total: Long,
    val page: Int,
    val pageSize: Int,
)

fun <T, R> Page<T>.toPagedResponse(entry: (T) -> R) =
    PagedResponse(
        items = items.map(entry),
        total = total,
        page = page,
        pageSize = pageSize,
    )
