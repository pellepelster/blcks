package de.solidblocks.cloud.api.diff

import de.solidblocks.cloud.api.resources.BaseLabeledInfrastructureResource
import de.solidblocks.cloud.api.resources.BaseLabeledInfrastructureResourceRuntime

fun createLabelDiff(
    resource: BaseLabeledInfrastructureResource<*>,
    runtime: BaseLabeledInfrastructureResourceRuntime,
    ignoredLabelPrefixes: List<String> = emptyList(),
): List<ResourceDiffItem> = createLabelDiff(resource.labels, runtime.labels, ignoredLabelPrefixes)

fun createLabelDiff(
    resourceLabels: Map<String, String>,
    runtimeLabels: Map<String, String>,
    ignoredLabelPrefixes: List<String> = emptyList(),
): List<ResourceDiffItem> {
    val declared = resourceLabels.filter { label -> ignoredLabelPrefixes.none { label.key.startsWith(it) } }
    val live = runtimeLabels.filter { label -> ignoredLabelPrefixes.none { label.key.startsWith(it) } }

    val missingLabels =
        declared
            .filter { !live.containsKey(it.key) }
            .map { ResourceDiffItem("label '${it.key}'", missing = true) }

    val deletedLabels =
        live
            .filter { !declared.containsKey(it.key) }
            .map { ResourceDiffItem("label '${it.key}'", changed = true) }

    val changedLabels =
        declared.mapNotNull {
            val actual = live[it.key] ?: return@mapNotNull null

            if (actual != it.value) {
                ResourceDiffItem(
                    "label '${it.key}'",
                    changed = true,
                    expectedValue = it.value,
                    actualValue = actual,
                )
            } else {
                null
            }
        }

    return missingLabels + changedLabels + deletedLabels
}
