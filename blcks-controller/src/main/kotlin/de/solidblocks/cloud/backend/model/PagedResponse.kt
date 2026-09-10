package de.solidblocks.cloud.backend.model

import de.solidblocks.cloud.model.Page

/**
 * One window into a list, and how many entries the whole list holds, so a reader can page through
 * it. Every paginated endpoint answers this shape, whatever it lists.
 *
 * The window is called `items` and not `entries`, because the Kotlin client generator renames a
 * field called `entries` (it collides with `Enum.entries`) and the shape has to read the same in
 * every generated client.
 *
 * [page] is 0-based, so the first window is page `0`. [total] counts every entry the request
 * matches, not the entries in this window, which is what a paginator needs to know how many pages
 * there are. A page past the end is an empty [items] with the same [total], not an error.
 *
 * The endpoint decides the largest [pageSize] it serves and holds the request to it; see
 * [Paging.MAX_PAGE_SIZE] for the value used where an endpoint has no reason of its own.
 */
data class PagedResponse<T>(
    val items: List<T>,
    val total: Long,
    val page: Int,
    val pageSize: Int,
)

/** Maps a repository or service [Page] onto the wire shape, one entry at a time. */
fun <T, R> Page<T>.toPagedResponse(entry: (T) -> R) =
    PagedResponse(
        items = items.map(entry),
        total = total,
        page = page,
        pageSize = pageSize,
    )
