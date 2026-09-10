package de.solidblocks.cloud.backend.model

import org.springframework.http.HttpStatus
import org.springframework.web.server.ResponseStatusException

/**
 * The `page` and `pageSize` query parameters every paginated endpoint takes, and the one place that
 * decides what a valid pair is.
 *
 * Both reach the store as an offset and a limit, so both are refused here rather than handed on: a
 * negative page is a broken query, and an unbounded page size is an unbounded read. A page past the
 * end of the list is not refused, because a list can shrink between two reads of it and a reader on
 * the last page must not get an error for standing still.
 */
object Paging {
    /** The first page, for a request that names none. */
    const val DEFAULT_PAGE = 0

    /** How many entries a page holds where the request names no size. */
    const val DEFAULT_PAGE_SIZE = 50

    /**
     * The largest page an endpoint serves unless it has a reason of its own, such as an entry that
     * is expensive to build. One read must stay bounded whatever a caller asks for.
     */
    const val MAX_PAGE_SIZE = 200

    /** The 0-based page of the request; [DEFAULT_PAGE] where it names none. */
    fun page(page: Int?): Int =
        (page ?: DEFAULT_PAGE).also {
            if (it < 0) {
                throw ResponseStatusException(HttpStatus.BAD_REQUEST, "page out of range")
            }
        }

    /**
     * The page size of the request, held to [max]. [default] is what a request that names no size
     * gets, and must itself be within [max].
     */
    fun pageSize(
        pageSize: Int?,
        max: Int = MAX_PAGE_SIZE,
        default: Int = DEFAULT_PAGE_SIZE,
    ): Int =
        (pageSize ?: default.coerceAtMost(max)).also {
            if (it !in 1..max) {
                throw ResponseStatusException(HttpStatus.BAD_REQUEST, "page size out of range")
            }
        }
}
