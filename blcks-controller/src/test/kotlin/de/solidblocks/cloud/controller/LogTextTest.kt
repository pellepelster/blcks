package de.solidblocks.cloud.controller

import de.solidblocks.base.EncryptedSecret
import de.solidblocks.base.entities.ActivityLogId
import de.solidblocks.base.entities.ArtifactId
import de.solidblocks.base.entities.ArtifactResourceId
import de.solidblocks.base.entities.ConnectDeviceId
import de.solidblocks.base.entities.ConnectDeviceName
import de.solidblocks.base.entities.ConnectDeviceResourceId
import de.solidblocks.base.entities.DeploymentId
import de.solidblocks.base.entities.DeploymentInstanceId
import de.solidblocks.base.entities.DeploymentInstanceResourceId
import de.solidblocks.base.entities.DeploymentResourceId
import de.solidblocks.base.entities.DomainId
import de.solidblocks.base.entities.DomainName
import de.solidblocks.base.entities.DomainResourceId
import de.solidblocks.base.entities.Entity
import de.solidblocks.base.entities.EnvironmentId
import de.solidblocks.base.entities.EnvironmentName
import de.solidblocks.base.entities.EnvironmentResourceId
import de.solidblocks.base.entities.HealthId
import de.solidblocks.base.entities.LogsAccountId
import de.solidblocks.base.entities.LogsProjectId
import de.solidblocks.base.entities.ProviderId
import de.solidblocks.base.entities.ProviderName
import de.solidblocks.base.entities.ResourceGroupId
import de.solidblocks.base.entities.ResourceGroupName
import de.solidblocks.base.entities.ResourceGroupResourceId
import de.solidblocks.base.entities.SecretId
import de.solidblocks.base.entities.ServerId
import de.solidblocks.base.entities.ServerName
import de.solidblocks.base.entities.ServerResourceId
import de.solidblocks.base.entities.ServerTypeId
import de.solidblocks.base.entities.ServerTypeName
import de.solidblocks.base.entities.ServiceEnvironmentId
import de.solidblocks.base.entities.ServiceEnvironmentResourceId
import de.solidblocks.base.entities.ServiceEnvironmentServerId
import de.solidblocks.base.entities.ServiceId
import de.solidblocks.base.entities.ServiceName
import de.solidblocks.base.entities.ServiceResourceId
import de.solidblocks.base.entities.StatusId
import de.solidblocks.base.entities.TakeoutId
import de.solidblocks.base.entities.TakeoutResourceId
import de.solidblocks.base.entities.TenantId
import de.solidblocks.base.entities.TenantName
import de.solidblocks.base.entities.TenantResourceId
import de.solidblocks.base.entities.UserId
import de.solidblocks.base.entities.UserName
import de.solidblocks.base.entities.UserResourceId
import de.solidblocks.cloud.api.diff.ResourceDiff
import de.solidblocks.cloud.api.diff.ResourceDiffItem
import de.solidblocks.cloud.api.diff.ResourceDiffStatus
import de.solidblocks.cloud.api.diff.activityLogEntries
import de.solidblocks.cloud.api.diff.logText
import de.solidblocks.cloud.api.health.HealthStatus
import de.solidblocks.cloud.api.resources.BaseInfrastructureResource
import de.solidblocks.cloud.api.resources.BaseInfrastructureResourceRuntime
import de.solidblocks.cloud.api.resources.BaseResource
import de.solidblocks.cloud.api.resources.BaseResourceLookup
import de.solidblocks.cloud.model.User
import de.solidblocks.cloud.model.artifacts.ArtifactEntity
import de.solidblocks.cloud.model.artifacts.ArtifactType
import de.solidblocks.cloud.model.connect.ConnectDeviceEntity
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.deployments.DeploymentInstanceEntity
import de.solidblocks.cloud.model.deployments.DeploymentStatus
import de.solidblocks.cloud.model.domains.DomainEntity
import de.solidblocks.cloud.model.domains.DomainStatus
import de.solidblocks.cloud.model.environments.EnvironmentEntity
import de.solidblocks.cloud.model.environments.EnvironmentStatus
import de.solidblocks.cloud.model.log.ActivityLogEntity
import de.solidblocks.cloud.model.log.ActivityLogSeverity
import de.solidblocks.cloud.model.providers.ProviderEntity
import de.solidblocks.cloud.model.references.DeploymentEntityReference
import de.solidblocks.cloud.model.references.DomainEntityReference
import de.solidblocks.cloud.model.references.EnvironmentEntityReference
import de.solidblocks.cloud.model.references.ResourceGroupEntityReference
import de.solidblocks.cloud.model.references.ServerEntityReference
import de.solidblocks.cloud.model.references.ServerTypeEntityReference
import de.solidblocks.cloud.model.references.ServiceEntityReference
import de.solidblocks.cloud.model.references.TenantEntityReference
import de.solidblocks.cloud.model.resourcegroups.ResourceGroupEntity
import de.solidblocks.cloud.model.secrets.SecretEntity
import de.solidblocks.cloud.model.secrets.SecretType
import de.solidblocks.cloud.model.servers.EnvironmentServerEntity
import de.solidblocks.cloud.model.servers.ServerEntity
import de.solidblocks.cloud.model.servers.TenantServerEntity
import de.solidblocks.cloud.model.servertypes.DiskType
import de.solidblocks.cloud.model.servertypes.ServerTypeEntity
import de.solidblocks.cloud.model.serviceenvironments.ServiceEnvironmentEntity
import de.solidblocks.cloud.model.serviceenvironments.ServiceEnvironmentServerEntity
import de.solidblocks.cloud.model.services.ServiceEntity
import de.solidblocks.cloud.model.services.ServiceStatus
import de.solidblocks.cloud.model.status.HealthEntity
import de.solidblocks.cloud.model.status.StatusEntity
import de.solidblocks.cloud.model.status.StatusEntityRaw
import de.solidblocks.cloud.model.takeouts.TakeoutEntity
import de.solidblocks.cloud.model.takeouts.TakeoutStatus
import de.solidblocks.cloud.model.tenants.TenantEntity
import de.solidblocks.cloud.model.tenants.TenantStatus
import de.solidblocks.core.lookup.SecretLookup
import de.solidblocks.hetzner.cloud.model.HetznerLocation
import de.solidblocks.hetzner.cloud.model.HetznerServerType
import de.solidblocks.hetzner.cloud.resources.FloatingIpType
import de.solidblocks.provisioner.ansible.AnsibleRoles
import de.solidblocks.provisioner.ansible.AnsibleRolesLookup
import de.solidblocks.provisioner.aws.iam.AwsIamPolicies
import de.solidblocks.provisioner.aws.iam.AwsIamUser
import de.solidblocks.provisioner.aws.iam.AwsIamUserLookup
import de.solidblocks.provisioner.aws.s3.AwsS3Bucket
import de.solidblocks.provisioner.aws.s3.AwsS3BucketLookup
import de.solidblocks.provisioner.hetzner.cloud.dnsrecord.HetznerDnsRecord
import de.solidblocks.provisioner.hetzner.cloud.dnsrecord.HetznerDnsRecordLookup
import de.solidblocks.provisioner.hetzner.cloud.dnszone.HetznerDnsZone
import de.solidblocks.provisioner.hetzner.cloud.dnszone.HetznerDnsZoneLookup
import de.solidblocks.provisioner.hetzner.cloud.firewall.HetznerFirewall
import de.solidblocks.provisioner.hetzner.cloud.firewall.HetznerFirewallLookup
import de.solidblocks.provisioner.hetzner.cloud.floatingip.HetznerFloatingIp
import de.solidblocks.provisioner.hetzner.cloud.floatingip.HetznerFloatingIpLookup
import de.solidblocks.provisioner.hetzner.cloud.network.HetznerNetwork
import de.solidblocks.provisioner.hetzner.cloud.network.HetznerNetworkLookup
import de.solidblocks.provisioner.hetzner.cloud.network.HetznerSubnet
import de.solidblocks.provisioner.hetzner.cloud.network.HetznerSubnetLookup
import de.solidblocks.provisioner.hetzner.cloud.server.HetznerServer
import de.solidblocks.provisioner.hetzner.cloud.server.HetznerServerLookup
import de.solidblocks.provisioner.hetzner.cloud.ssh.HetznerSSHKey
import de.solidblocks.provisioner.hetzner.cloud.ssh.HetznerSSHKeyLookup
import de.solidblocks.provisioner.hetzner.cloud.volume.HetznerVolume
import de.solidblocks.provisioner.hetzner.cloud.volume.HetznerVolumeLookup
import de.solidblocks.provisioner.hetzner.utils.ByteSize
import de.solidblocks.provisioner.libvirt.LibvirtVm
import de.solidblocks.provisioner.libvirt.LibvirtVmLookup
import de.solidblocks.provisioner.postgresql.PostgresqlInstance
import de.solidblocks.provisioner.postgresql.database.PostgresqlDatabase
import de.solidblocks.provisioner.postgresql.grant.PostgresqlDatabaseGrant
import de.solidblocks.provisioner.postgresql.user.PostgresqlUser
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.MethodOrderer
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestMethodOrder
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider
import org.springframework.core.type.filter.AssignableTypeFilter
import java.time.Instant
import java.util.UUID

@TestMethodOrder(MethodOrderer.MethodName::class)
class LogTextTest {
    @Test
    fun `StatusEntity names itself by its uuid`() {
        STATUS shouldBeAndPrint "status ($ENTITY_UUID)"
    }

    @Test
    fun `StatusEntityRaw names itself by its uuid`() {
        RAW_STATUS shouldBeAndPrint "status ($ENTITY_UUID)"
    }

    @Test
    fun `HealthEntity names itself by its uuid`() {
        HEALTH shouldBeAndPrint "health ($ENTITY_UUID)"
    }

    @Test
    fun `ActivityLogEntity names itself by its uuid`() {
        ACTIVITY_LOG shouldBeAndPrint "activity log ($ENTITY_UUID)"
    }

    @Test
    fun `SecretEntity names itself by its uuid`() {
        SECRET shouldBeAndPrint "secret ($ENTITY_UUID)"
    }

    @Test
    fun `ProviderEntity names itself by its name`() {
        PROVIDER shouldBeAndPrint "provider 'hetzner'"
    }

    @Test
    fun `ServerTypeEntity names itself by its name`() {
        SERVER_TYPE shouldBeAndPrint "server type 'cx21'"
    }

    @Test
    fun `ServerTypeEntityReference reads like its entity`() {
        SERVER_TYPE_REFERENCE shouldBeAndPrint "server type 'cx21'"
    }

    @Test
    fun `ArtifactEntity names itself by its name`() {
        ARTIFACT shouldBeAndPrint "artifact 'application-jar'"
    }

    @Test
    fun `TakeoutEntity names itself by its name`() {
        TAKEOUT shouldBeAndPrint "takeout 'website'"
    }

    @Test
    fun `User names itself by its name`() {
        USER shouldBeAndPrint "user 'alice'"
    }

    @Test
    fun `TenantEntity names itself by its name`() {
        TENANT shouldBeAndPrint "account 'acme'"
    }

    @Test
    fun `ResourceGroupEntity names itself by its name`() {
        RESOURCE_GROUP shouldBeAndPrint "resource group 'apps'"
    }

    @Test
    fun `EnvironmentEntity names itself by its name`() {
        ENVIRONMENT shouldBeAndPrint "environment 'production'"
    }

    @Test
    fun `ServiceEntity names itself by its name`() {
        SERVICE shouldBeAndPrint "service 'website'"
    }

    @Test
    fun `DomainEntity names itself by its name`() {
        DOMAIN shouldBeAndPrint "domain 'site.example.com'"
    }

    @Test
    fun `ConnectDeviceEntity names itself by its name`() {
        CONNECT_DEVICE shouldBeAndPrint "connect device 'pelle-laptop'"
    }

    @Test
    fun `ServerEntity names itself by its name`() {
        SERVER shouldBeAndPrint "server 'web-1'"
    }

    /** The three assignment states of a server are all servers, and say so separately. */
    @Test
    fun `TenantServerEntity reads like an unassigned server`() {
        TENANT_SERVER shouldBeAndPrint "server 'web-1'"
    }

    @Test
    fun `EnvironmentServerEntity reads like an unassigned server`() {
        ENVIRONMENT_SERVER shouldBeAndPrint "server 'web-1'"
    }

    /**
     * A deployment has no name: the entity says what it is, the reference addresses it. It names
     * the pair in the same shape as the pair names itself, so the two read alike in one log.
     */
    @Test
    fun `DeploymentEntity names itself by its service and environment`() {
        DEPLOYMENT shouldBeAndPrint "deployment of service 'website' in environment 'production'"
    }

    /** Named after its two parents, which is the whole of what the pair is. */
    @Test
    fun `ServiceEnvironmentEntity names itself by its service and environment`() {
        SERVICE_ENVIRONMENT shouldBeAndPrint "service 'website' in environment 'production'"
    }

    /** One machine of a rollout: which rollout, and which machine. */
    @Test
    fun `DeploymentInstanceEntity names itself by its deployment and its server`() {
        DEPLOYMENT.instances.single() shouldBeAndPrint "deployment (deployment-rid) on server 'web-1'"
    }

    /** A slot says which machine plays which part, and is read beside the pair that owns it. */
    @Test
    fun `ServiceEnvironmentServerEntity names itself by its server and its part`() {
        SERVICE_ENVIRONMENT.servers.single() shouldBeAndPrint "server 'web-1' as slot default/0"
    }

    @Test
    fun `DeploymentEntityReference names itself by its resource id`() {
        DEPLOYMENT_REFERENCE shouldBeAndPrint "deployment (deployment-rid)"
    }

    @Test
    fun `TenantEntityReference reads like its entity`() {
        TENANT_REFERENCE shouldBeAndPrint "account 'acme'"
    }

    @Test
    fun `ResourceGroupEntityReference reads like its entity`() {
        RESOURCE_GROUP_REFERENCE shouldBeAndPrint "resource group 'apps'"
    }

    @Test
    fun `EnvironmentEntityReference reads like its entity`() {
        ENVIRONMENT_REFERENCE shouldBeAndPrint "environment 'production'"
    }

    @Test
    fun `ServiceEntityReference reads like its entity`() {
        SERVICE_REFERENCE shouldBeAndPrint "service 'website' version 0"
    }

    @Test
    fun `ServerEntityReference reads like its entity`() {
        SERVER_REFERENCE shouldBeAndPrint "server 'web-1'"
    }

    @Test
    fun `DomainEntityReference reads like its entity`() {
        DOMAIN_REFERENCE shouldBeAndPrint "domain 'site.example.com'"
    }

    @Test
    fun `HetznerServer names itself by its name`() {
        HETZNER_SERVER shouldBeAndPrint "server 'web-1'"
    }

    /** A server that has a private address carries it: which one it got is what a reader is after. */
    @Test
    fun `HetznerServer on a subnet names the address it was given`() {
        HETZNER_SERVER_ON_SUBNET shouldBeAndPrint "server 'web-1' (10.0.1.5)"
    }

    @Test
    fun `HetznerServerLookup reads like the server it stands for`() {
        HETZNER_SERVER_LOOKUP shouldBeAndPrint "server 'web-1'"
    }

    @Test
    fun `HetznerVolume names itself by its name`() {
        VOLUME shouldBeAndPrint "volume 'data'"
    }

    @Test
    fun `HetznerVolumeLookup reads like the volume it stands for`() {
        VOLUME_LOOKUP shouldBeAndPrint "volume 'data'"
    }

    @Test
    fun `HetznerNetwork names itself by its name and range`() {
        NETWORK shouldBeAndPrint "network 'internal' (10.0.0.0/16)"
    }

    /** The lookup has no range to name - it is the network's name that resolves it. */
    @Test
    fun `HetznerNetworkLookup names the network without its range`() {
        NETWORK_LOOKUP shouldBeAndPrint "network 'internal'"
    }

    @Test
    fun `HetznerSubnet names itself by its range`() {
        SUBNET shouldBeAndPrint "subnet '10.0.1.0/24'"
    }

    @Test
    fun `HetznerSubnetLookup reads like the subnet it stands for`() {
        SUBNET_LOOKUP shouldBeAndPrint "subnet '10.0.1.0/24'"
    }

    @Test
    fun `HetznerFirewall names itself by its name`() {
        FIREWALL shouldBeAndPrint "firewall 'web'"
    }

    @Test
    fun `HetznerFirewallLookup reads like the firewall it stands for`() {
        FIREWALL_LOOKUP shouldBeAndPrint "firewall 'web'"
    }

    @Test
    fun `HetznerFloatingIp names itself by its name`() {
        FLOATING_IP shouldBeAndPrint "floating IP 'ingress'"
    }

    @Test
    fun `HetznerFloatingIpLookup reads like the floating IP it stands for`() {
        FLOATING_IP_LOOKUP shouldBeAndPrint "floating IP 'ingress'"
    }

    @Test
    fun `HetznerSSHKey names itself by its name`() {
        SSH_KEY shouldBeAndPrint "SSH key 'deploy'"
    }

    @Test
    fun `HetznerSSHKeyLookup reads like the key it stands for`() {
        SSH_KEY_LOOKUP shouldBeAndPrint "SSH key 'deploy'"
    }

    @Test
    fun `HetznerDnsZone names itself by its name`() {
        DNS_ZONE shouldBeAndPrint "DNS zone 'example.com'"
    }

    @Test
    fun `HetznerDnsZoneLookup reads like the zone it stands for`() {
        DNS_ZONE_LOOKUP shouldBeAndPrint "DNS zone 'example.com'"
    }

    /** A record is only addressable as a name in a zone, and only unique with its type. */
    @Test
    fun `HetznerDnsRecord names itself by its name in its zone and its type`() {
        DNS_RECORD shouldBeAndPrint "DNS record 'www.example.com/A'"
    }

    @Test
    fun `HetznerDnsRecordLookup names the record without its type`() {
        DNS_RECORD_LOOKUP shouldBeAndPrint "DNS record 'www.example.com'"
    }

    @Test
    fun `AwsS3Bucket names itself by its name`() {
        S3_BUCKET shouldBeAndPrint "S3 bucket 'tenant1-default'"
    }

    @Test
    fun `AwsS3BucketLookup reads like the bucket it stands for`() {
        S3_BUCKET_LOOKUP shouldBeAndPrint "S3 bucket 'tenant1-default'"
    }

    @Test
    fun `AwsIamUser names itself by its name`() {
        IAM_USER shouldBeAndPrint "IAM user 'tenant1-default'"
    }

    @Test
    fun `AwsIamUserLookup reads like the user it stands for`() {
        IAM_USER_LOOKUP shouldBeAndPrint "IAM user 'tenant1-default'"
    }

    @Test
    fun `LibvirtVm names itself by its name`() {
        LIBVIRT_VM shouldBeAndPrint "vm 'vm-1'"
    }

    @Test
    fun `LibvirtVmLookup reads like the vm it stands for`() {
        LIBVIRT_VM_LOOKUP shouldBeAndPrint "vm 'vm-1'"
    }

    /** Roles are named after the machine they are applied to, and the scope they are applied in. */
    @Test
    fun `AnsibleRoles names itself by the server it is applied to`() {
        SERVER_ROLES shouldBeAndPrint "ansible roles 'web-1-machine-ansible-roles'"
    }

    @Test
    fun `AnsibleRolesLookup reads like the roles it stands for`() {
        SERVER_ROLES_LOOKUP shouldBeAndPrint "ansible roles 'web-1-ansible-roles'"
    }

    @Test
    fun `PostgresqlUser names itself by its name`() {
        POSTGRESQL_USER shouldBeAndPrint "postgresql user 'reporting'"
    }

    @Test
    fun `PostgresqlUserLookup reads like the user it stands for`() {
        POSTGRESQL_USER_LOOKUP shouldBeAndPrint "postgresql user 'reporting'"
    }

    @Test
    fun `PostgresqlDatabase names itself by its name`() {
        POSTGRESQL_DATABASE shouldBeAndPrint "postgresql database 'orders'"
    }

    @Test
    fun `PostgresqlDatabaseLookup reads like the database it stands for`() {
        POSTGRESQL_DATABASE_LOOKUP shouldBeAndPrint "postgresql database 'orders'"
    }

    /** A grant is not a thing with a name of its own - it is who may use what. */
    @Test
    fun `PostgresqlDatabaseGrant names the user and the database`() {
        POSTGRESQL_GRANT shouldBeAndPrint "postgresql grant for user 'reporting' on database 'orders'"
    }

    @Test
    fun `PostgresqlDatabaseGrantLookup reads like the grant it stands for`() {
        POSTGRESQL_GRANT_LOOKUP shouldBeAndPrint "postgresql grant for user 'reporting' on database 'orders'"
    }

    /** A secret's name is its type and what it belongs to; the value never gets written anywhere. */
    @Test
    fun `SecretLookup names itself by its type and scope`() {
        SECRET_LOOKUP shouldBeAndPrint "secret 'api-secret-$ENTITY_UUID'"
    }

    @Test
    fun `an item with nothing set has no changes`() {
        ResourceDiffItem("serverType") shouldBeAndPrint "serverType has no changes"
    }

    @Test
    fun `a changed item says it changed`() {
        ResourceDiffItem("serverType", changed = true) shouldBeAndPrint "serverType changed"
    }

    @Test
    fun `an item that triggers a recreate says what it costs`() {
        ResourceDiffItem("image", triggersRecreate = true) shouldBeAndPrint "image changed and requires recreate"
    }

    @Test
    fun `a recreate outranks a plain change`() {
        ResourceDiffItem("image", changed = true, triggersRecreate = true) shouldBeAndPrint
            "image changed and requires recreate"
    }

    @Test
    fun `a missing item says it is missing`() {
        ResourceDiffItem("image", missing = true) shouldBeAndPrint "image is missing"
    }

    @Test
    fun `missing outranks everything else the item carries`() {
        ResourceDiffItem(
            "image",
            changed = true,
            triggersRecreate = true,
            missing = true,
            expectedValue = "debian-12",
            actualValue = "debian-11",
        ) shouldBeAndPrint "image is missing"
    }

    @Test
    fun `an item with both values says what it should be and what it was`() {
        ResourceDiffItem("serverType", changed = true, expectedValue = "cx22", actualValue = "cx11") shouldBeAndPrint
            "serverType should be 'cx22' but was 'cx11'"
    }

    @Test
    fun `an item with no actual value says it was empty`() {
        ResourceDiffItem("serverType", changed = true, expectedValue = "cx22") shouldBeAndPrint
            "serverType should be 'cx22' but was '<empty>'"
    }

    @Test
    fun `an item with no expected value says it should be empty`() {
        ResourceDiffItem("serverType", changed = true, actualValue = "cx11") shouldBeAndPrint
            "serverType should be '<empty>' but was 'cx11'"
    }

    @Test
    fun `a value that is not a string renders as it prints itself`() {
        ResourceDiffItem("cores", changed = true, expectedValue = 4, actualValue = 2) shouldBeAndPrint
            "cores should be '4' but was '2'"
    }

    @Test
    fun `values outrank both the recreate and the changed flag`() {
        ResourceDiffItem(
            "serverType",
            changed = true,
            triggersRecreate = true,
            expectedValue = "cx22",
            actualValue = "cx11",
        ) shouldBeAndPrint "serverType should be 'cx22' but was 'cx11'"
    }

    @Test
    fun `an item named after a property takes the name of the property`() {
        ResourceDiffItem(::serverType, changed = true) shouldBeAndPrint "serverType changed"
    }

    @Test
    fun `a changed resource renders its changes as sub entries`() {
        val entries =
            listOf(
                diff(
                    ResourceDiffStatus.has_changes,
                    listOf(
                        ResourceDiffItem("serverType", changed = true, expectedValue = "cx22", actualValue = "cx11"),
                        ResourceDiffItem("image", triggersRecreate = true),
                    ),
                ),
            ).activityLogEntries()

        entries.single().line shouldBe "resource testresource 'resource1' has changes"
        entries.single().changes shouldContainExactly
            listOf(
                "serverType should be 'cx22' but was 'cx11'",
                "image changed and requires recreate",
            )
    }

    @Test
    fun `an unchanged item of a changed resource is not rendered`() {
        val entries =
            listOf(
                diff(
                    ResourceDiffStatus.has_changes,
                    listOf(
                        ResourceDiffItem("serverType", changed = true),
                        ResourceDiffItem("image"),
                    ),
                ),
            ).activityLogEntries()

        entries.single().changes shouldContainExactly listOf("serverType changed")
    }

    @Test
    fun `a missing resource renders as missing`() {
        listOf(diff(ResourceDiffStatus.missing)).activityLogEntries().single().line shouldBe
            "resource testresource 'resource1' is missing"
    }

    @Test
    fun `a resource whose parent is missing renders as missing without sub entries`() {
        val entry = listOf(diff(ResourceDiffStatus.parent_missing)).activityLogEntries().single()

        entry.line shouldBe "resource testresource 'resource1' is missing"
        entry.changes.shouldBeEmpty()
    }

    @Test
    fun `a tainted resource renders as tainted`() {
        listOf(diff(ResourceDiffStatus.tainted)).activityLogEntries().single().line shouldBe
            "resource testresource 'resource1' is tainted"
    }

    @Test
    fun `a resource of unknown status renders as a warning`() {
        val entry = listOf(diff(ResourceDiffStatus.unknown)).activityLogEntries().single()

        entry.line shouldBe "could not determine status for resource testresource 'resource1'"
        entry.warning shouldBe true
    }

    @Test
    fun `a duplicate renders the error the provisioner reported, as a warning`() {
        val entry =
            listOf(diff(ResourceDiffStatus.duplicate, duplicateErrorMessage = "two of those"))
                .activityLogEntries()
                .single()

        entry.line shouldBe "two of those"
        entry.warning shouldBe true
    }

    @Test
    fun `an up to date resource renders nothing`() {
        listOf(diff(ResourceDiffStatus.up_to_date)).activityLogEntries().shouldBeEmpty()
    }

    @Test
    fun `only the resources with something to do about them are rendered`() {
        val entries =
            listOf(
                diff(ResourceDiffStatus.up_to_date),
                diff(ResourceDiffStatus.missing),
                diff(ResourceDiffStatus.up_to_date),
            ).activityLogEntries()

        entries.map { it.line } shouldContainExactly listOf("resource testresource 'resource1' is missing")
    }

    /**
     * Every entity, reference and resource on the classpath is tested above, and nothing is tested
     * that no longer exists: a test named for its subject stands for one implementation.
     */
    @Test
    fun `logText implementations all have a test of their own`() {
        testedClassNames() shouldBe
            scan(Entity::class.java, "de.solidblocks.cloud.model", "de.solidblocks.base.entities") +
            scan(BaseResource::class.java, "de.solidblocks.provisioner", "de.solidblocks.core.lookup")
    }

    /**
     * Asserts one log text and prints it as `<class>: <text>`, so running the class leaves the whole
     * vocabulary on stdout in one block. The assertions pin each line; reading them side by side
     * says whether the set is worth pinning.
     */
    private infix fun Entity<*>.shouldBeAndPrint(expected: String) = printAndAssert(this, logText(), expected)

    private infix fun BaseResource.shouldBeAndPrint(expected: String) = printAndAssert(this, logText(), expected)

    private infix fun ResourceDiffItem.shouldBeAndPrint(expected: String) = printAndAssert(this, logText(), expected)

    private fun printAndAssert(
        subject: Any,
        logText: String,
        expected: String,
    ) {
        println("%-30s %s".format("${subject::class.java.simpleName}:", logText))
        logText shouldBe expected
    }

    /** The subject of every test named for one - the first word of the test name, capitalized. */
    private fun testedClassNames() =
        this::class.java.declaredMethods
            .filter { it.isAnnotationPresent(Test::class.java) }
            .map { it.name.substringBefore(' ') }
            .filter { it.first().isUpperCase() }
            .toSet()

    /** The concrete classes on the classpath assignable to [type] - interfaces and abstracts are skipped. */
    private fun scan(
        type: Class<*>,
        vararg packages: String,
    ): Set<String> {
        val scanner = ClassPathScanningCandidateComponentProvider(false)
        scanner.addIncludeFilter(AssignableTypeFilter(type))
        return packages
            .flatMap { scanner.findCandidateComponents(it) }
            .mapNotNull { it.beanClassName }
            .map { it.substringAfterLast('.') }
            .toSet()
    }

    private fun diff(
        status: ResourceDiffStatus,
        changes: List<ResourceDiffItem> = emptyList(),
        duplicateErrorMessage: String? = null,
    ) = ResourceDiff(TestResource("resource1"), status, duplicateErrorMessage, changes)

    /** The property an item can be named after, and the subject of the last item test. */
    private val serverType = "cx22"

    private class TestResourceRuntime : BaseInfrastructureResourceRuntime()

    private class TestResourceLookup(
        name: String,
    ) : BaseResourceLookup<TestResourceRuntime>(name, emptySet()) {
        override fun logText() = "testresource '$name'"
    }

    private class TestResource(
        name: String,
    ) : BaseInfrastructureResource<TestResourceRuntime>(name, emptySet()) {
        override fun asLookup() = TestResourceLookup(name)

        override val lookupType = TestResourceLookup::class

        override fun logText() = "testresource '$name'"
    }

    companion object {
        private const val ENTITY_UUID = "0e6f7c2a-1b3d-4c5e-8f90-a1b2c3d4e5f6"

        private val ID = UUID.fromString(ENTITY_UUID)
        private val TIMESTAMP = Instant.parse("2026-01-01T00:00:00Z")

        private val STATUS = StatusEntity(StatusId(ID), ID, TenantStatus.idle, TIMESTAMP)

        private val RAW_STATUS = StatusEntityRaw(StatusId(ID), ID, "ok", TIMESTAMP)

        private val HEALTH = HealthEntity(HealthId(ID), ID, HealthStatus.healthy, TIMESTAMP)

        private val TENANT_REFERENCE =
            TenantEntityReference(TenantId(ID), TenantResourceId("tenant-rid"), TenantName("acme"), LogsAccountId(1))

        private val RESOURCE_GROUP_REFERENCE =
            ResourceGroupEntityReference(
                ResourceGroupId(ID),
                ResourceGroupResourceId("resource-group-rid"),
                ResourceGroupName("apps"),
                TENANT_REFERENCE,
            )

        private val ENVIRONMENT_REFERENCE =
            EnvironmentEntityReference(
                EnvironmentId(ID),
                EnvironmentResourceId("environment-rid"),
                EnvironmentName("production"),
                TENANT_REFERENCE,
                LogsProjectId(1),
            )

        private val SERVICE_REFERENCE =
            ServiceEntityReference(
                ServiceId(ID),
                ServiceResourceId("service-rid"),
                ServiceName("website"),
                "pages",
                0,
                RESOURCE_GROUP_REFERENCE,
            )

        private val SERVER_REFERENCE = ServerEntityReference(ServerId(ID), ServerResourceId("server-rid"), ServerName("web-1"))

        private val DOMAIN_REFERENCE =
            DomainEntityReference(DomainId(ID), DomainResourceId("domain-rid"), DomainName("site.example.com"))

        /** What a takeout carries for its deployment: addressable, but with no name to show. */
        private val DEPLOYMENT_REFERENCE =
            DeploymentEntityReference(DeploymentId(ID), DeploymentResourceId("deployment-rid"))

        private val SERVER_TYPE_REFERENCE = ServerTypeEntityReference(ServerTypeId(ID), ServerTypeName("cx21"))

        private val ACTIVITY_LOG =
            ActivityLogEntity(
                id = ActivityLogId(ID),
                line = "tenant 'acme' created",
                severity = ActivityLogSeverity.info,
                timestamp = TIMESTAMP,
                parent = null,
                tenant = TENANT_REFERENCE,
                resourceGroup = null,
                environment = null,
                service = null,
                deployment = null,
                server = null,
                domain = null,
                actor = null,
            )

        private val SECRET =
            SecretEntity(
                id = SecretId(ID),
                type = SecretType.ServerApiSecret,
                scope = ServerId(ID),
                generation = 1,
                secret = EncryptedSecret("ciphertext", "salt", 1),
                retired = null,
                created = TIMESTAMP,
                updated = null,
            )

        private val PROVIDER = ProviderEntity(ProviderId(ID), ProviderName("hetzner"), "hetzner-cloud")

        private val SERVER_TYPE = ServerTypeEntity(ServerTypeId(ID), ServerTypeName("cx21"), PROVIDER, 2, 4096, 40, DiskType.SSD)

        private val ARTIFACT =
            ArtifactEntity(
                id = ArtifactId(ID),
                resourceId = ArtifactResourceId("artifact-rid"),
                type = ArtifactType.JavaSpringJar,
                scope = ServiceId(ID),
                service = SERVICE_REFERENCE,
                generation = 1,
                filename = "app.jar",
                contentType = "application/java-archive",
                sizeBytes = 1024,
                sha256 = "0".repeat(64),
                inspection = null,
                created = TIMESTAMP,
            )

        private val TAKEOUT =
            TakeoutEntity(
                id = TakeoutId(ID),
                resourceId = TakeoutResourceId("takeout-rid"),
                deployment = DEPLOYMENT_REFERENCE,
                service = SERVICE_REFERENCE,
                environment = ENVIRONMENT_REFERENCE,
                status = StatusEntity(StatusId(ID), ID, TakeoutStatus.created, TIMESTAMP),
                sizeBytes = null,
                sha256 = null,
                error = null,
                created = TIMESTAMP,
                started = null,
                finished = null,
                updated = null,
            )

        private val USER = User(UserId(ID), UserName("alice"), UserResourceId("user-rid"), "sub-alice", TenantId(ID), TIMESTAMP)

        private val TENANT =
            TenantEntity(
                id = TenantId(ID),
                name = TenantName("acme"),
                resourceId = TenantResourceId("tenant-rid"),
                logsAccountId = LogsAccountId(1),
                health = HEALTH,
                status = StatusEntity(StatusId(ID), ID, TenantStatus.idle, TIMESTAMP),
                resourceGroups = emptyList(),
                environments = emptyList(),
            )

        private val RESOURCE_GROUP =
            ResourceGroupEntity(
                ResourceGroupId(ID),
                ResourceGroupName("apps"),
                ResourceGroupResourceId("resource-group-rid"),
                TENANT_REFERENCE,
            )

        private val ENVIRONMENT =
            EnvironmentEntity(
                id = EnvironmentId(ID),
                name = EnvironmentName("production"),
                resourceId = EnvironmentResourceId("environment-rid"),
                logsProjectId = LogsProjectId(1),
                health = HEALTH,
                status = StatusEntity(StatusId(ID), ID, EnvironmentStatus.idle, TIMESTAMP),
                tenant = TENANT_REFERENCE,
                publicDefault = true,
                created = TIMESTAMP,
            )

        private val SERVICE =
            ServiceEntity(
                id = ServiceId(ID),
                name = ServiceName("website"),
                resourceId = ServiceResourceId("service-rid"),
                health = HEALTH,
                status = StatusEntity(StatusId(ID), ID, ServiceStatus.idle, TIMESTAMP),
                type = "pages",
                version = 1,
                created = TIMESTAMP,
                updated = null,
                deleted = null,
                resourceGroup = RESOURCE_GROUP_REFERENCE,
            )

        private val DEPLOYMENT =
            DeploymentEntity(
                id = DeploymentId(ID),
                resourceId = DeploymentResourceId("deployment-rid"),
                service = SERVICE_REFERENCE,
                instances =
                    listOf(
                        DeploymentInstanceEntity(
                            id = DeploymentInstanceId(ID),
                            resourceId = DeploymentInstanceResourceId("deployment-instance-rid"),
                            deployment =
                                DeploymentEntityReference(
                                    DeploymentId(ID),
                                    DeploymentResourceId("deployment-rid"),
                                ),
                            server = SERVER_REFERENCE,
                            role = "default",
                            index = 0,
                            created = TIMESTAMP,
                            updated = null,
                        ),
                    ),
                version = 1,
                supersededBy = null,
                environment = ENVIRONMENT_REFERENCE,
                created = TIMESTAMP,
                deletionRequested = null,
                deleted = null,
                health = HEALTH,
                status = StatusEntity(StatusId(ID), ID, DeploymentStatus.idle, TIMESTAMP),
            )

        private val SERVICE_ENVIRONMENT =
            ServiceEnvironmentEntity(
                id = ServiceEnvironmentId(ID),
                resourceId = ServiceEnvironmentResourceId("service-environment-rid"),
                service = SERVICE_REFERENCE,
                environment = ENVIRONMENT_REFERENCE,
                servers =
                    listOf(
                        ServiceEnvironmentServerEntity(
                            id = ServiceEnvironmentServerId(ID),
                            serviceEnvironment = ServiceEnvironmentId(ID),
                            server = SERVER_REFERENCE,
                            role = "default",
                            index = 0,
                            serverDeleted = null,
                            created = TIMESTAMP,
                            updated = null,
                        ),
                    ),
                created = TIMESTAMP,
                updated = null,
            )

        private val DOMAIN =
            DomainEntity(
                id = DomainId(ID),
                name = DomainName("site.example.com"),
                resourceId = DomainResourceId("domain-rid"),
                tenant = TENANT_REFERENCE,
                assignment = null,
                health = HEALTH,
                status = StatusEntity(StatusId(ID), ID, DomainStatus.idle, TIMESTAMP),
                verified = TIMESTAMP,
                verificationToken = "0123456789abcdef0123456789abcdef",
                created = TIMESTAMP,
                updated = null,
            )

        private val CONNECT_DEVICE =
            ConnectDeviceEntity(
                id = ConnectDeviceId(ID),
                resourceId = ConnectDeviceResourceId("device-rid"),
                name = ConnectDeviceName("pelle-laptop"),
                tenant = TENANT_REFERENCE,
                publicKey = "xTIBA5rboUvnH4htodjb6e697QjLERt1NAB4mZqp8Dg=",
                address = "10.190.0.2",
                created = TIMESTAMP,
                lastSeen = null,
            )

        private val SERVER =
            ServerEntity(ServerId(ID), ServerResourceId("server-rid"), ServerName("web-1"), SERVER_TYPE_REFERENCE, null, null)

        private val TENANT_SERVER =
            TenantServerEntity(
                ServerId(ID),
                ServerResourceId("server-rid"),
                ServerName("web-1"),
                SERVER_TYPE_REFERENCE,
                null,
                null,
                TENANT_REFERENCE,
            )

        private val ENVIRONMENT_SERVER =
            EnvironmentServerEntity(
                ServerId(ID),
                ServerResourceId("server-rid"),
                ServerName("web-1"),
                SERVER_TYPE_REFERENCE,
                null,
                null,
                ENVIRONMENT_REFERENCE,
            )

        private val SSH_PRIVATE_KEY = SecretLookup(SecretType.ServerSshPrivateKey, ServerId(ID))

        private val SSH_PUBLIC_KEY = SecretLookup(SecretType.ServerSshPublicKey, ServerId(ID))

        private val SSH_HOST_PRIVATE_KEY = SecretLookup(SecretType.ServerSshHostPrivateKey, ServerId(ID))

        private val SSH_HOST_PUBLIC_KEY = SecretLookup(SecretType.ServerSshHostPublicKey, ServerId(ID))

        private val SECRET_LOOKUP = SecretLookup(SecretType.ServerApiSecret, ServerId(ID))

        private val NETWORK_LOOKUP = HetznerNetworkLookup("internal")

        private val NETWORK = HetznerNetwork("internal", "10.0.0.0/16")

        private val SUBNET = HetznerSubnet("10.0.1.0/24", NETWORK_LOOKUP)

        private val SUBNET_LOOKUP = HetznerSubnetLookup("10.0.1.0/24", NETWORK_LOOKUP)

        private val HETZNER_SERVER = HetznerServer("web-1", HetznerLocation.nbg1, HetznerServerType.cx23, "#cloud-config")

        private val HETZNER_SERVER_ON_SUBNET =
            HetznerServer(
                "web-1",
                HetznerLocation.nbg1,
                HetznerServerType.cx23,
                "#cloud-config",
                subnet = SUBNET_LOOKUP,
                privateIp = "10.0.1.5",
            )

        private val HETZNER_SERVER_LOOKUP = HetznerServerLookup("web-1")

        private val VOLUME = HetznerVolume("data", HetznerLocation.nbg1, ByteSize.fromGigabytes(10))

        private val VOLUME_LOOKUP = HetznerVolumeLookup("data")

        private val FIREWALL = HetznerFirewall("web", emptyList(), appliedToLabels = emptyMap())

        private val FIREWALL_LOOKUP = HetznerFirewallLookup("web")

        private val FLOATING_IP = HetznerFloatingIp("ingress", FloatingIpType.ipv4, HetznerLocation.nbg1)

        private val FLOATING_IP_LOOKUP = HetznerFloatingIpLookup("ingress")

        private val SSH_KEY = HetznerSSHKey("deploy", "ssh-ed25519 AAAA", emptyMap())

        private val SSH_KEY_LOOKUP = HetznerSSHKeyLookup("deploy")

        private val DNS_ZONE = HetznerDnsZone("example.com")

        private val DNS_ZONE_LOOKUP = HetznerDnsZoneLookup("example.com")

        private val DNS_RECORD = HetznerDnsRecord("www", DNS_ZONE_LOOKUP, emptyList(), emptyList())

        private val DNS_RECORD_LOOKUP = HetznerDnsRecordLookup("www", DNS_ZONE_LOOKUP)

        private val S3_BUCKET = AwsS3Bucket("tenant1-default", "eu-central-1")

        private val S3_BUCKET_LOOKUP = AwsS3BucketLookup("tenant1-default")

        private val IAM_USER = AwsIamUser("tenant1-default", AwsIamPolicies.bucketWritePolicy(S3_BUCKET.arn))

        private val IAM_USER_LOOKUP = AwsIamUserLookup("tenant1-default")

        private val LIBVIRT_VM =
            LibvirtVm(
                "vm-1",
                SSH_PRIVATE_KEY,
                SSH_PUBLIC_KEY,
                SSH_HOST_PRIVATE_KEY,
                SSH_HOST_PUBLIC_KEY,
                2,
                4096,
                20,
            )

        private val LIBVIRT_VM_LOOKUP = LibvirtVmLookup("vm-1")

        private val SERVER_ROLES = AnsibleRoles(HETZNER_SERVER_LOOKUP, SSH_PRIVATE_KEY, SSH_HOST_PUBLIC_KEY, "machine") { emptyList() }

        private val SERVER_ROLES_LOOKUP = AnsibleRolesLookup("web-1-ansible-roles")

        private val POSTGRESQL_INSTANCE =
            PostgresqlInstance(
                HETZNER_SERVER_LOOKUP,
                SSH_PRIVATE_KEY,
                SSH_HOST_PUBLIC_KEY,
                "rds",
                SecretLookup(SecretType.ServicePostgresqlSuperuserPassword, ServiceEnvironmentId(ID)),
            )

        private val POSTGRESQL_OWNER =
            PostgresqlUser(
                "orders",
                SecretLookup(SecretType.ServicePostgresqlUserPassword("orders"), ServiceEnvironmentId(ID)),
                POSTGRESQL_INSTANCE,
            )

        private val POSTGRESQL_USER =
            PostgresqlUser(
                "reporting",
                SecretLookup(SecretType.ServicePostgresqlUserPassword("reporting"), ServiceEnvironmentId(ID)),
                POSTGRESQL_INSTANCE,
            )

        private val POSTGRESQL_USER_LOOKUP = POSTGRESQL_USER.asLookup()

        private val POSTGRESQL_DATABASE = PostgresqlDatabase("orders", POSTGRESQL_OWNER, POSTGRESQL_INSTANCE)

        private val POSTGRESQL_DATABASE_LOOKUP = POSTGRESQL_DATABASE.asLookup()

        private val POSTGRESQL_GRANT =
            PostgresqlDatabaseGrant(POSTGRESQL_USER, POSTGRESQL_DATABASE, false, true, false, POSTGRESQL_INSTANCE)

        private val POSTGRESQL_GRANT_LOOKUP = POSTGRESQL_GRANT.asLookup()
    }
}
