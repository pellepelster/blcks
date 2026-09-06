package de.solidblocks.cloud.api.diff

import de.solidblocks.cloud.api.resources.BaseLabeledInfrastructureResource
import de.solidblocks.cloud.api.resources.BaseLabeledInfrastructureResourceRuntime

/**
 * The difference between the labels a resource is declared with and the ones it carries at its
 * provider: one item per key that is not there yet, no longer wanted, or holds another value.
 *
 * Every provider that labels its resources reports drift the same way, so a label added to a
 * resource reads alike whether it is a hetzner label or an AWS tag.
 *
 * A key that starts with one of [ignoredLabelPrefixes] is left out of the comparison. That is for
 * the labels a provisioner keeps for itself - the hashes hetzner records what a server was created
 * with - which are not declared on the resource and would otherwise read as deleted on every run.
 *
 * A label change never asks for a recreate: a label is set on a live resource.
 */
fun createLabelDiff(
    resource: BaseLabeledInfrastructureResource<*>,
    runtime: BaseLabeledInfrastructureResourceRuntime,
    ignoredLabelPrefixes: List<String> = emptyList(),
): List<ResourceDiffItem> = createLabelDiff(resource.labels, runtime.labels, ignoredLabelPrefixes)

/** [createLabelDiff] on two plain maps, for a provisioner whose runtime carries no label map. */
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
