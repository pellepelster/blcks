package de.solidblocks.cloud.controller.provisioner

import de.solidblocks.base.entities.ActivityLogId
import de.solidblocks.base.entities.Entity
import de.solidblocks.cloud.backend.log.ActivityLogService
import de.solidblocks.cloud.model.log.ActivityLogSeverity
import io.github.oshai.kotlinlogging.KotlinLogging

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

    private class Target(
        val activityLogService: ActivityLogService,
        val entity: Entity<*>,
    )

    companion object {
        fun loggerOnly() = ActivityLogContext(null, null, null)
    }

    fun indent(): ActivityLogContext = ActivityLogContext(target, this, buffer)

    private var lastEntry: ActivityLogId? = null

    private data class Line(
        val severity: ActivityLogSeverity,
        val message: String,
        val context: ActivityLogContext,
    )

    private class LineBuffer {
        val lines = mutableListOf<Line>()
        var flushed = false
    }

    fun info(message: String) = write(ActivityLogSeverity.info, message)

    fun warning(message: String) = write(ActivityLogSeverity.warning, message)

    fun error(message: String) = write(ActivityLogSeverity.error, message)

    fun debug(message: String) {
        logger.debug { message }
    }

    fun flush() {
        val buffer = buffer ?: return
        if (buffer.flushed) return
        buffer.flushed = true

        val held = buffer.lines.toList()
        buffer.lines.clear()
        held.forEach { it.context.record(it.severity, it.message) }
    }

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
