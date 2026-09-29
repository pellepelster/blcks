package de.solidblocks.provisioner.hetzner.cloud.firewall

import de.solidblocks.cloud.api.DestroyableResourceProvisioner
import de.solidblocks.cloud.api.Error
import de.solidblocks.cloud.api.ProvisionerApplyContext
import de.solidblocks.cloud.api.ProvisionerDestroyContext
import de.solidblocks.cloud.api.ProvisionerDiffContext
import de.solidblocks.cloud.api.ProvisionerLookupContext
import de.solidblocks.cloud.api.ResourceLookupProvider
import de.solidblocks.cloud.api.ResourceProvisioner
import de.solidblocks.cloud.api.Result
import de.solidblocks.cloud.api.Success
import de.solidblocks.cloud.api.diff.ResourceDiff
import de.solidblocks.cloud.api.diff.ResourceDiffItem
import de.solidblocks.cloud.api.diff.ResourceDiffStatus.has_changes
import de.solidblocks.cloud.api.diff.ResourceDiffStatus.missing
import de.solidblocks.cloud.api.diff.ResourceDiffStatus.up_to_date
import de.solidblocks.hetzner.cloud.HetznerApi
import de.solidblocks.hetzner.cloud.model.HetznerApiErrorType
import de.solidblocks.hetzner.cloud.model.HetznerApiException
import de.solidblocks.hetzner.cloud.resources.FirewallApplyToResourcesRequest
import de.solidblocks.hetzner.cloud.resources.FirewallCreateRequest
import de.solidblocks.hetzner.cloud.resources.FirewallLabelSelector
import de.solidblocks.hetzner.cloud.resources.FirewallRemoveFromResourcesRequest
import de.solidblocks.hetzner.cloud.resources.FirewallResource
import de.solidblocks.hetzner.cloud.resources.FirewallResourceType
import de.solidblocks.hetzner.cloud.resources.FirewallSetRulesRequest
import de.solidblocks.hetzner.cloud.resources.FirewallUpdateRequest
import de.solidblocks.provisioner.hetzner.cloud.BaseHetznerProvisioner
import de.solidblocks.provisioner.hetzner.utils.joinToStringOrEmpty
import kotlin.reflect.KClass

class HetznerFirewallProvisioner(
    api: HetznerApi,
) : BaseHetznerProvisioner(api),
    ResourceLookupProvider<HetznerFirewallLookup, HetznerFirewallRuntime>,
    ResourceProvisioner<HetznerFirewall, HetznerFirewallRuntime, HetznerFirewallLookup>,
    DestroyableResourceProvisioner<HetznerFirewallLookup> {
    constructor(hcloudToken: String) : this(HetznerApi(hcloudToken))

    override suspend fun lookup(
        lookup: HetznerFirewallLookup,
        context: ProvisionerLookupContext,
    ) = lookupInternal(lookup)

    suspend fun lookupInternal(lookup: HetznerFirewallLookup) =
        api.firewalls.get(lookup.name)?.let {
            val appliedToLabels =
                it.appliedTo
                    .flatMap {
                        it.labelSelector?.selector?.split(",")?.map {
                            it.split("=").let {
                                if (it.count() != 2) {
                                    throw RuntimeException("invalid label selector: $it")
                                }

                                Pair(it[0], it[1])
                            }
                        } ?: emptyList()
                    }.toMap()

            HetznerFirewallRuntime(it.id, it.name, it.rules, it.labels, appliedToLabels)
        }

    override suspend fun diff(
        resource: HetznerFirewall,
        context: ProvisionerDiffContext,
    ): Result<ResourceDiff> {
        val runtime = lookup(resource.asLookup(), context) ?: return Success(ResourceDiff(resource, missing))

        val changes = mutableListOf<ResourceDiffItem>()

        if (resource.rules.toSet() != runtime.rules.toSet()) {
            changes.add(
                ResourceDiffItem(
                    "rules",
                    changed = true,
                    expectedValue =
                        resource.rules.joinToStringOrEmpty("; ") {
                            it.logText()
                        },
                    actualValue =
                        runtime.rules.joinToStringOrEmpty("; ") {
                            it.logText()
                        },
                ),
            )
        }

        if (resource.appliedToLabels != runtime.appliedToLabels) {
            changes.add(
                ResourceDiffItem(
                    "label selectors",
                    changed = true,
                    expectedValue =
                        resource.appliedToLabels.entries.joinToStringOrEmpty {
                            "${it.key}=${it.value}"
                        },
                    actualValue =
                        runtime.appliedToLabels.entries.joinToStringOrEmpty {
                            "${it.key}=${it.value}"
                        },
                ),
            )
        }

        changes.addAll(createLabelDiff(resource, runtime))

        return Success(
            if (changes.isEmpty()) {
                ResourceDiff(resource, up_to_date)
            } else {
                ResourceDiff(resource, has_changes, changes = changes)
            },
        )
    }

    override suspend fun apply(
        resource: HetznerFirewall,
        context: ProvisionerApplyContext,
    ): Result<HetznerFirewallRuntime> {
        val runtime = lookup(resource.asLookup(), context)

        if (runtime == null) {
            api.firewalls.create(
                FirewallCreateRequest(
                    name = resource.name,
                    rules = resource.rules,
                    labels = resource.labels,
                ),
            )
        } else {
            api.firewalls.update(runtime.id, FirewallUpdateRequest(labels = resource.labels))

            if (resource.rules.toSet() != runtime.rules.toSet()) {
                val actions = api.firewalls.setRules(runtime.id, FirewallSetRulesRequest(resource.rules))
                api.firewalls.waitForAction(actions)
            }
        }

        val fw = lookup(resource.asLookup(), context) ?: return Error("error applying ${resource.logText()}")

        // apply_to_resources adds a selector and keeps the old one, so a changed selector is
        // removed first: otherwise the firewall keeps filtering the machines it no longer targets
        if (fw.appliedToLabels.isNotEmpty() && fw.appliedToLabels != resource.appliedToLabels) {
            val actions =
                api.firewalls.removeFromResources(
                    fw.id,
                    FirewallRemoveFromResourcesRequest(listOf(labelSelectorResource(fw.appliedToLabels))),
                )
            api.firewalls.waitForAction(actions)
        }

        // skipped when already in place: hetzner answers FIREWALL_ALREADY_APPLIED, which the api
        // client logs as an error on every apply
        if (resource.appliedToLabels.isNotEmpty() && fw.appliedToLabels != resource.appliedToLabels) {
            try {
                api.firewalls.applyToResources(
                    fw.id,
                    FirewallApplyToResourcesRequest(listOf(labelSelectorResource(resource.appliedToLabels))),
                )
            } catch (e: HetznerApiException) {
                if (e.error.code != HetznerApiErrorType.FIREWALL_ALREADY_APPLIED) {
                    return Error(e.error.message)
                }
            }
        }

        return Success(lookup(resource.asLookup(), context) ?: fw)
    }

    private fun labelSelectorResource(labels: Map<String, String>) =
        FirewallResource(
            FirewallResourceType.LABEL_SELECTOR,
            labelSelector = FirewallLabelSelector(labels.map { "${it.key}=${it.value}" }.joinToString(",")),
        )

    override suspend fun destroy(
        lookup: HetznerFirewallLookup,
        context: ProvisionerDestroyContext,
    ): Boolean {
        val firewall = api.firewalls.get(lookup.name) ?: return false

        // hetzner refuses to delete a firewall that is still applied (RESOURCE_IN_USE), so it is
        // taken off every server and label selector first
        if (firewall.appliedTo.isNotEmpty()) {
            val actions =
                api.firewalls.removeFromResources(
                    firewall.id,
                    FirewallRemoveFromResourcesRequest(
                        firewall.appliedTo.map { FirewallResource(it.type, it.server, it.labelSelector) },
                    ),
                )
            api.firewalls.waitForAction(actions)
        }

        return api.firewalls.delete(firewall.id)
    }

    override val supportedLookupType: KClass<*> = HetznerFirewallLookup::class

    override val supportedResourceType: KClass<*> = HetznerFirewall::class
}
