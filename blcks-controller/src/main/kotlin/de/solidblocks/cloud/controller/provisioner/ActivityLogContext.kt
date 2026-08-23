package de.solidblocks.cloud.controller.provisioner

import de.solidblocks.base.entities.ActivityLogId
import de.solidblocks.base.entities.Entity
import de.solidblocks.cloud.backend.log.ActivityLogService
import de.solidblocks.cloud.model.log.ActivityLogSeverity
import io.github.oshai.kotlinlogging.KotlinLogging

/**
 * Writes what a provisioning run does into [entity]'s activity log: the orchestration's own lines
 * ("will create …", "applying …") and whatever the resource provisioners report through their
 * context.
 *
 * [indent] becomes the log's parent/child tree - an indented context's lines hang under the last
 * line its parent wrote - so a run reads as one nested entry rather than a flat list. There is no
 * indentation depth to carry: the tree is the nesting.
 *
 * ```
 * planning changes for resource group app
 *   will create server 'tenant1-default-app-x1'
 * rolling out changes for resource group app
 *   applying server 'tenant1-default-app-x1'
 *     waiting for creation of server 'tenant1-default-app-x1'
 * ```
 *
 * A recurring diff would otherwise fill the log with runs that found nothing to do, so a context
 * can be [buffered]: its lines are held until something worth recording appears - a warning, an
 * error, or an explicit [flush] once the diff found changes - and [discard]ed otherwise. The apply
 * phase logs unbuffered: it only runs when there are changes, and its progress should show while
 * it happens rather than after it finished.
 *
 * Not thread safe: a run writes its lines in order, one after the other.
 */
class ActivityLogContext private constructor(
    private val target: Target?,
    private val parentContext: ActivityLogContext?,
    private val buffer: LineBuffer?,
) {
    private val logger = KotlinLogging.logger {}

    constructor(
        activityLogService: ActivityLogService,
        entity: Entity<*>,
        buffered: Boolean = false,
    ) : this(Target(activityLogService, entity), null, if (buffered) LineBuffer() else null)

    /** Where recorded lines go; absent for a context that only writes to the application log. */
    private class Target(
        val activityLogService: ActivityLogService,
        val entity: Entity<*>,
    )

    /**
     * A context with no entity behind it: every line still reaches the application log, none is
     * recorded. What a provisioning run gets when it belongs to no entity - a bare diff, a test.
     */
    companion object {
        fun loggerOnly() = ActivityLogContext(null, null, null)
    }

    /**
     * A context whose lines hang under the last line this one wrote, which is what makes a run
     * read as one nested entry. It shares the buffer, so a run is held or written as a whole.
     */
    fun indent(): ActivityLogContext = ActivityLogContext(target, this, buffer)

    /** The entry this context wrote last; what an indented context hangs its lines under. */
    private var lastEntry: ActivityLogId? = null

    private data class Line(
        val severity: ActivityLogSeverity,
        val message: String,
        val context: ActivityLogContext,
    )

    /** Shared by a context and everything indented from it: one run buffers as a whole. */
    private class LineBuffer {
        val lines = mutableListOf<Line>()
        var flushed = false
    }

    fun info(message: String) = write(ActivityLogSeverity.info, message)

    fun warning(message: String) = write(ActivityLogSeverity.warning, message)

    fun error(message: String) = write(ActivityLogSeverity.error, message)

    /** Working detail for whoever debugs a run, not part of the record the user reads. */
    fun debug(message: String) {
        logger.debug { message }
    }

    /**
     * Writes everything held so far and stops holding lines back, for a run that turned out to
     * have something to say. Without a buffer, or once flushed, this does nothing.
     */
    fun flush() {
        val buffer = buffer ?: return
        if (buffer.flushed) return
        buffer.flushed = true

        // In the order they were logged, so a heading is written before the lines that hang
        // under it and every parent id is known by the time a child needs it.
        val held = buffer.lines.toList()
        buffer.lines.clear()
        held.forEach { it.context.record(it.severity, it.message) }
    }

    /** Drops what is held: the run found nothing worth recording. */
    fun discard() {
        buffer?.lines?.clear()
    }

    private fun write(
        severity: ActivityLogSeverity,
        message: String,
    ) {
        logger.info { message }

        val buffer = buffer
        if (buffer == null || buffer.flushed) {
            record(severity, message)
            return
        }

        buffer.lines.add(Line(severity, message, this))
        // a run that hit trouble is worth recording whole, so anything held comes with it
        if (severity != ActivityLogSeverity.info) flush()
    }

    private fun record(
        severity: ActivityLogSeverity,
        message: String,
    ) {
        val target = target ?: return
        lastEntry = target.activityLogService.log(target.entity, severity, message, parentContext?.lastEntry)
    }
}
