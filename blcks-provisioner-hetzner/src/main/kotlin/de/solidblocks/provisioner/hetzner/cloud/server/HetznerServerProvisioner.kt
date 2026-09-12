package de.solidblocks.provisioner.hetzner.cloud.server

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
import de.solidblocks.cloud.api.lookup.ListableResourceLookupProvider
import de.solidblocks.hetzner.cloud.HetznerApi
import de.solidblocks.hetzner.cloud.model.HetznerApiErrorType
import de.solidblocks.hetzner.cloud.model.HetznerApiException
import de.solidblocks.hetzner.cloud.resources.ServerCreateRequest
import de.solidblocks.hetzner.cloud.resources.ServerNetworkAttachRequest
import de.solidblocks.hetzner.cloud.resources.ServerStatus
import de.solidblocks.hetzner.cloud.resources.ServerUpdateRequest
import de.solidblocks.provisioner.hetzner.HetznerConstants.sshKeysLabel
import de.solidblocks.provisioner.hetzner.HetznerConstants.userDataLabel
import de.solidblocks.provisioner.hetzner.cloud.BaseHetznerProvisioner
import de.solidblocks.provisioner.hetzner.utils.HetznerLabels
import de.solidblocks.provisioner.hetzner.utils.WaitConfig
import de.solidblocks.provisioner.hetzner.utils.equalsIgnoreOrder
import de.solidblocks.provisioner.hetzner.utils.joinToStringOrEmpty
import de.solidblocks.provisioner.hetzner.utils.waitForCondition
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlin.reflect.KClass
import kotlin.time.Duration.Companion.seconds

class HetznerServerProvisioner(
    api: HetznerApi,
) : BaseHetznerProvisioner(api),
    ResourceLookupProvider<HetznerServerLookup, HetznerServerRuntime>,
    ResourceProvisioner<HetznerServer, HetznerServerRuntime, HetznerServerLookup>,
    DestroyableResourceProvisioner<HetznerServerLookup>,
    ListableResourceLookupProvider<HetznerServerLookup> {
    constructor(hcloudToken: String) : this(HetznerApi(hcloudToken))

    private val logger = KotlinLogging.logger {}

    override suspend fun lookup(
        lookup: HetznerServerLookup,
        context: ProvisionerLookupContext,
    ) = lookupInternal(lookup, context)

    suspend fun lookupInternal(
        lookup: HetznerServerLookup,
        context: ProvisionerLookupContext,
    ) = api.servers.get(lookup.name)?.toRuntime(api, context)

    override suspend fun apply(
        resource: HetznerServer,
        context: ProvisionerApplyContext,
    ): Result<HetznerServerRuntime> {
        var server = lookup(resource.asLookup(), context)
        val sshKeys =
            resource.sshKeys.map {
                context.lookup(it)
                    ?: return Error<HetznerServerRuntime>("failed to lookup ${it.logText()}")
            }

        val volumes =
            resource.volumes.map {
                context.lookup(it)
                    ?: return Error<HetznerServerRuntime>("failed to resolve ${it.logText()}")
            }

        val labels =
            HetznerLabels().let {
                it.addHashedLabel(sshKeysLabel, sshKeys.joinToString { it.fingerprint })
                it.addHashedLabel(userDataLabel, resource.userData)
                it.rawLabels()
            } + resource.labels

        if (server == null) {
            logger.info { "server '${resource.name}' not found, creating" }

            logger.debug(
                "using ssh key(s): ${
                    sshKeys.let {
                        if (it.isEmpty()) {
                            "<none>"
                        } else {
                            it.joinToString(", ") { "${it.name} (${it.id})" }
                        }
                    }
                }",
            )
            logger.debug(
                "using volume(s): ${
                    volumes.let {
                        if (it.isEmpty()) {
                            "<none>"
                        } else {
                            it.joinToString(", ") { "${it.name} (${it.id})" }
                        }
                    }
                }",
            )
            logger.info {
                "creating server '${resource.name}' with ssh keys ${sshKeys.joinToString(", ") { "${it.name} (${it.id})" }}"
            }
            val request =
                ServerCreateRequest(
                    resource.name,
                    resource.location,
                    resource.type,
                    image = resource.image,
                    userData = resource.userData,
                    sshKeys = sshKeys.map { it.id },
                    volumes = volumes.map { it.id },
                    labels = labels,
                    // A machine reads the network it sits on when it boots: one attached while
                    // it runs holds the address at the provider, and its own interface stays
                    // unconfigured until something reboots it. So a machine that is to hold a
                    // private address is made stopped, attached below, and started after that.
                    startAfterCreate = if (resource.privateIp != null) false else null,
                )

            val createRequest =
                try {
                    api.servers.create(request)
                } catch (e: HetznerApiException) {
                    when (e.error.code) {
                        HetznerApiErrorType.RESOURCE_UNAVAILABLE -> {
                            return Error<HetznerServerRuntime>("server type '${resource.type}' currently not available")
                        }

                        else -> throw e
                    }
                }

            if (
                !api.servers.waitForAction(createRequest.action) {
                    logger.info("waiting for creation of ${resource.logText()}")
                }
            ) {
                return Error(
                    "failed to wait for creation of '${resource.name}', you may need to remove the resource manually and retry",
                )
            }

            server = lookup(resource.asLookup(), context)
        }

        if (server == null) {
            return Error("server creation failed")
        }

        api.servers.update(server.id, ServerUpdateRequest(resource.name, labels))

        // Before the machine is attached to anything: the network of an environment is a resource
        // group of its own and may not be applied yet, and a failure below must not cost the
        // address that everything else reaches the machine at. On every apply, not only creation:
        // a re-created machine carries a new address, and whoever attached the callback wants the
        // current one.
        resource.afterApplyCallback?.invoke(server)

        if (resource.subnet != null) {
            val subnet =
                context.lookup(resource.subnet)
                    ?: return Error("subnet '${resource.subnet.name}' not found")

            if (resource.privateIp != null && server.privateIpv4 != null && server.privateIpv4 != resource.privateIp) {
                // The address a machine holds cannot be changed while it is attached. blcks gives
                // one machine one address for its whole life, thus this was given by hand: the
                // diff reports it on every cycle and no apply repairs it.
                logger.warn { "${resource.logText()} is attached at ${server.privateIpv4}, which no apply changes" }
            }

            if (resource.privateIp != null && server.privateIpv4 == null) {
                try {
                    val action =
                        api.servers.attachToNetwork(
                            server.id,
                            ServerNetworkAttachRequest(subnet.network, resource.privateIp),
                        )
                    api.networks.waitForAction(action) {
                        logger.info("waiting for attachment to ${subnet.logText()}")
                    }
                } catch (e: HetznerApiException) {
                    if (e.error.code != HetznerApiErrorType.SERVER_ALREADY_ATTACHED) {
                        return Error("Hetzner api error '${e.error.code}'")
                    }
                }
            }
        }

        // The machine a private address was made for is stopped until here, so that it reads the
        // network on its first boot. Started on any apply that finds it stopped, not only the one
        // that made it: an apply whose attachment above failed leaves it stopped, and the next
        // cycle has to carry it the rest of the way. Nothing in blcks stops a machine, thus a
        // stopped one is always a machine that has not finished being made.
        if (server.status == ServerStatus.off) {
            logger.info { "starting ${resource.logText()}" }
            val action = api.servers.powerOn(server.id)
            api.servers.waitForAction(action) {
                logger.info("waiting for ${resource.logText()} to start")
            }
        }

        if (resource.floatingIp != null) {
            val floatingIp =
                context.lookup(resource.floatingIp)
                    ?: return Error("floating IP '${resource.floatingIp.name}' not found")

            if (floatingIp.assigneeId != server.id) {
                val action = api.floatingIps.assign(floatingIp.id, server.id)
                api.floatingIps.waitForAction(action) {
                    logger.info("waiting for assignment of ${resource.floatingIp.logText()} to ${resource.logText()}")
                }
            }
        }

        return lookup(resource.asLookup(), context)?.let {
            logger.debug("${resource.logText()} has public ip ${it.publicIpv4 ?: "<none>"}")
            Success(it)
        } ?: Error("error creating ${resource.logText()}")
    }

    override suspend fun diff(
        resource: HetznerServer,
        context: ProvisionerDiffContext,
    ): Result<ResourceDiff> {
        val runtime = lookup(resource.asLookup(), context) ?: return Success(ResourceDiff(resource, missing))

        val changes = mutableListOf<ResourceDiffItem>()

        val labels = HetznerLabels(runtime.labels)

        val sshKeys =
            resource.sshKeys.map {
                context.lookup(it)
                    ?: return Error("failed to lookup ${it.logText()} while diffing ${resource.logText()}")
            }

        val sshKeysHash =
            labels.hashLabelMatches(sshKeysLabel, sshKeys.joinToString { it.fingerprint })
        changes.addAll(createLabelDiff(resource, runtime))

        val sshKeyHasPendingChanges = resource.sshKeys.any { context.hasPendingChange(it) }
        if (sshKeyHasPendingChanges) {
            changes.add(
                ResourceDiffItem(
                    "ssh keys",
                    triggersRecreate = true,
                    changed = true,
                    expectedValue = "<known after apply>",
                    actualValue = sshKeysHash.actualValue,
                ),
            )
        }

        if (!sshKeysHash.matches) {
            changes.add(
                ResourceDiffItem(
                    "ssh keys",
                    triggersRecreate = true,
                    changed = true,
                    expectedValue = sshKeysHash.expectedValue,
                    actualValue = sshKeysHash.actualValue,
                ),
            )
        }

        if (resource.location != runtime.location) {
            changes.add(
                ResourceDiffItem(
                    "location",
                    triggersRecreate = true,
                    changed = true,
                    expectedValue = resource.location,
                    actualValue = runtime.location,
                ),
            )
        }

        if (resource.privateIp != null && resource.privateIp != runtime.privateIpv4) {
            changes.add(
                ResourceDiffItem(
                    "private ip address",
                    triggersRecreate = false,
                    changed = true,
                    expectedValue = resource.privateIp,
                    actualValue = runtime.privateIpv4,
                ),
            )
        }

        if (resource.floatingIp != null) {
            val floatingIp = context.lookup(resource.floatingIp)

            if (floatingIp == null || floatingIp.assigneeId != runtime.id) {
                changes.add(
                    ResourceDiffItem(
                        "floating ip",
                        triggersRecreate = false,
                        changed = true,
                        expectedValue = resource.floatingIp.name,
                        actualValue = floatingIp?.assigneeId?.toString() ?: "<none>",
                    ),
                )
            }
        }

        val userDataHash =
            labels.hashLabelMatches(
                userDataLabel,
                resource.userData,
            )

        if (!userDataHash.matches) {
            changes.add(
                ResourceDiffItem(
                    "user data checksum",
                    triggersRecreate = true,
                    changed = true,
                    expectedValue = userDataHash.expectedValue,
                    actualValue = userDataHash.actualValue,
                ),
            )
        }

        if (resource.type != runtime.type) {
            changes.add(ResourceDiffItem("type", true, true, false, resource.type, runtime.type))
        }

        if (!(resource.volumes.map { it.name } equalsIgnoreOrder runtime.volumes.map { it.name })) {
            changes.add(
                ResourceDiffItem(
                    "volumes",
                    true,
                    true,
                    false,
                    resource.volumes.joinToStringOrEmpty { it.name },
                    runtime.volumes.joinToStringOrEmpty { it.name },
                ),
            )
        }

        if (resource.image != runtime.image) {
            changes.add(ResourceDiffItem("image", true, true, false, resource.image, runtime.image))
        }

        return Success(
            if (changes.isEmpty()) {
                ResourceDiff(resource, up_to_date)
            } else {
                ResourceDiff(resource, has_changes, changes = changes)
            },
        )
    }

    override suspend fun destroy(
        lookup: HetznerServerLookup,
        context: ProvisionerDestroyContext,
    ) = lookupInternal(lookup, context)?.let {
        val delete = api.servers.delete(it.id)
        api.servers.waitForAction(delete) {
            logger.info("waiting for deletion of ${lookup.logText()}")
        }

        WaitConfig(10, 2.seconds).waitForCondition {
            logger.info("waiting for deletion of ${lookup.logText()}")
            api.volumes.list().none { it.server == it.id }
        }
    } ?: false

    override suspend fun list(): List<HetznerServerLookup> = api.servers.list().map { HetznerServerLookup(it.name) }

    override val supportedLookupType: KClass<*> = HetznerServerLookup::class

    override val supportedResourceType: KClass<*> = HetznerServer::class
}
