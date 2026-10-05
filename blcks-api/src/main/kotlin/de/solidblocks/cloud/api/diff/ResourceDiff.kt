package de.solidblocks.cloud.api.diff

import de.solidblocks.cloud.api.diff.ResourceDiffStatus.duplicate
import de.solidblocks.cloud.api.diff.ResourceDiffStatus.has_changes
import de.solidblocks.cloud.api.diff.ResourceDiffStatus.missing
import de.solidblocks.cloud.api.diff.ResourceDiffStatus.parent_missing
import de.solidblocks.cloud.api.diff.ResourceDiffStatus.tainted
import de.solidblocks.cloud.api.diff.ResourceDiffStatus.unknown
import de.solidblocks.cloud.api.diff.ResourceDiffStatus.up_to_date
import de.solidblocks.cloud.api.resources.BaseInfrastructureResource
import java.io.StringWriter

fun List<ResourceDiff>.logText(): String {
    val sw = StringWriter()
    sw.append("\n")
    sw.appendLine("${" ".repeat(4)}changed resources:")

    for (resourceDiff in this.filter { it.hasChanges() }) {
        sw.appendLine("${" ".repeat(8)}- ${resourceDiff.resource.logText()}")
        for (diffItem in resourceDiff.changes) {
            sw.appendLine("${" ".repeat(12)}- ${diffItem.logText()}")
        }
    }

    sw.appendLine("${" ".repeat(4)}missing resources:")
    for (resourceDiff in this.filter { it.status == missing }) {
        sw.appendLine("${" ".repeat(8)}- ${resourceDiff.resource.logText()}")
        for (diffItem in resourceDiff.changes) {
            sw.appendLine("${" ".repeat(12)}- ${diffItem.logText()}")
        }
    }

    return sw.toString()
}

data class ResourceDiffLog(
    val line: String,
    val warning: Boolean = false,
    val changes: List<String> = emptyList(),
)

fun List<ResourceDiff>.activityLogEntries(): List<ResourceDiffLog> =
    mapNotNull { diff ->
        val resource = diff.resource.logText()

        when (diff.status) {
            up_to_date -> null
            has_changes -> ResourceDiffLog("resource $resource has changes", changes = diff.changedItems())
            missing -> ResourceDiffLog("resource $resource is missing", changes = diff.changedItems())
            parent_missing -> ResourceDiffLog("resource $resource is missing")
            tainted -> ResourceDiffLog("resource $resource is tainted")
            unknown -> ResourceDiffLog("could not determine status for resource $resource", warning = true)
            duplicate ->
                ResourceDiffLog(
                    diff.duplicateErrorMessage ?: "resource $resource is duplicated",
                    warning = true,
                )
        }
    }

private fun ResourceDiff.changedItems() = changes.filter { it.hasChanges() }.map { it.logText() }

@Suppress("ktlint:standard:enum-entry-name-case")
enum class ResourceDiffStatus {
    missing,
    parent_missing,
    up_to_date,
    unknown,
    has_changes,
    duplicate,
    tainted,
}

class ResourceDiff(
    val resource: BaseInfrastructureResource<*>,
    val status: ResourceDiffStatus,
    val duplicateErrorMessage: String? = null,
    val changes: List<ResourceDiffItem> = emptyList(),
) {
    fun needsRecreate(): Boolean =
        (status == ResourceDiffStatus.tainted && resource.taintRequiresRecreate) || changes.any { it.triggersRecreate }

    fun hasChanges(): Boolean = changes.any { it.hasChanges() }

    override fun toString(): String {
        when (status) {
            missing -> return "${resource.logText()} is missing"
            else -> {
                if (changes.isNotEmpty()) {
                    return "${resource.logText()} has changes = ${
                        changes.joinToString(", ")
                    }"
                }

                return "${resource.logText()} is up to date"
            }
        }
    }
}
