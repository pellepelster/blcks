package de.solidblocks.cloud.controller.testsupport

import de.solidblocks.base.EncryptedSecret
import de.solidblocks.base.entities.ActivityLogId
import de.solidblocks.base.entities.ArtifactId
import de.solidblocks.base.entities.ArtifactResourceId
import de.solidblocks.base.entities.DeploymentId
import de.solidblocks.base.entities.DeploymentInstanceId
import de.solidblocks.base.entities.DeploymentInstanceResourceId
import de.solidblocks.base.entities.DeploymentResourceId
import de.solidblocks.base.entities.DomainId
import de.solidblocks.base.entities.DomainName
import de.solidblocks.base.entities.DomainResourceId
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
import de.solidblocks.cloud.api.health.HealthStatus
import de.solidblocks.cloud.model.User
import de.solidblocks.cloud.model.artifacts.ArtifactEntity
import de.solidblocks.cloud.model.artifacts.ArtifactType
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
import java.time.Instant
import java.util.UUID

/**
 * One of everything the platform models, built once and shared: the entities, the references they
 * carry, the resources a provisioner takes and the lookups that address them.
 *
 * Every subject shares one uuid and one timestamp, so a test reading them side by side sees a
 * format rather than data, which is what [de.solidblocks.cloud.controller.LogTextTest] renders them
 * for. Anything asserting against a whole entity takes it from here.
 */
object TestEntities {
    const val ENTITY_UUID = "0e6f7c2a-1b3d-4c5e-8f90-a1b2c3d4e5f6"

    val ID = UUID.fromString(ENTITY_UUID)
    val TIMESTAMP = Instant.parse("2026-01-01T00:00:00Z")

    val STATUS = StatusEntity(StatusId(ID), ID, TenantStatus.idle, TIMESTAMP)

    val RAW_STATUS = StatusEntityRaw(StatusId(ID), ID, "ok", TIMESTAMP)

    val HEALTH = HealthEntity(HealthId(ID), ID, HealthStatus.healthy, TIMESTAMP)

    val TENANT_REFERENCE =
        TenantEntityReference(TenantId(ID), TenantResourceId("tenant-rid"), TenantName("acme"), LogsAccountId(1))

    val RESOURCE_GROUP_REFERENCE =
        ResourceGroupEntityReference(
            ResourceGroupId(ID),
            ResourceGroupResourceId("resource-group-rid"),
            ResourceGroupName("apps"),
            TENANT_REFERENCE,
        )

    val ENVIRONMENT_REFERENCE =
        EnvironmentEntityReference(
            EnvironmentId(ID),
            EnvironmentResourceId("environment-rid"),
            EnvironmentName("production"),
            TENANT_REFERENCE,
            LogsProjectId(1),
        )

    val SERVICE_REFERENCE =
        ServiceEntityReference(
            ServiceId(ID),
            ServiceResourceId("service-rid"),
            ServiceName("website"),
            "pages",
            0,
            RESOURCE_GROUP_REFERENCE,
        )

    val SERVER_REFERENCE = ServerEntityReference(ServerId(ID), ServerResourceId("server-rid"), ServerName("web-1"))

    val DOMAIN_REFERENCE =
        DomainEntityReference(DomainId(ID), DomainResourceId("domain-rid"), DomainName("site.example.com"))

    /** What a takeout carries for its deployment: addressable, but with no name to show. */
    val DEPLOYMENT_REFERENCE =
        DeploymentEntityReference(DeploymentId(ID), DeploymentResourceId("deployment-rid"))

    val SERVER_TYPE_REFERENCE = ServerTypeEntityReference(ServerTypeId(ID), ServerTypeName("cx21"))

    val ACTIVITY_LOG =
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

    val SECRET =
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

    val PROVIDER = ProviderEntity(ProviderId(ID), ProviderName("hetzner"), "hetzner-cloud")

    val SERVER_TYPE = ServerTypeEntity(ServerTypeId(ID), ServerTypeName("cx21"), PROVIDER, 2, 4096, 40, DiskType.SSD)

    val ARTIFACT =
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

    val TAKEOUT =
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

    val USER = User(UserId(ID), UserName("alice"), UserResourceId("user-rid"), "sub-alice", TenantId(ID), TIMESTAMP)

    val TENANT =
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

    val RESOURCE_GROUP =
        ResourceGroupEntity(
            ResourceGroupId(ID),
            ResourceGroupName("apps"),
            ResourceGroupResourceId("resource-group-rid"),
            TENANT_REFERENCE,
        )

    val ENVIRONMENT =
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

    val SERVICE =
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

    val DEPLOYMENT =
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

    val DOMAIN =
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

    val SERVER =
        ServerEntity(ServerId(ID), ServerResourceId("server-rid"), ServerName("web-1"), SERVER_TYPE_REFERENCE, null, null)

    val TENANT_SERVER =
        TenantServerEntity(
            ServerId(ID),
            ServerResourceId("server-rid"),
            ServerName("web-1"),
            SERVER_TYPE_REFERENCE,
            null,
            null,
            TENANT_REFERENCE,
        )

    val ENVIRONMENT_SERVER =
        EnvironmentServerEntity(
            ServerId(ID),
            ServerResourceId("server-rid"),
            ServerName("web-1"),
            SERVER_TYPE_REFERENCE,
            null,
            null,
            ENVIRONMENT_REFERENCE,
        )

    val SSH_PRIVATE_KEY = SecretLookup(SecretType.ServerSshPrivateKey, ServerId(ID))

    val SSH_PUBLIC_KEY = SecretLookup(SecretType.ServerSshPublicKey, ServerId(ID))

    val SSH_HOST_PRIVATE_KEY = SecretLookup(SecretType.ServerSshHostPrivateKey, ServerId(ID))

    val SSH_HOST_PUBLIC_KEY = SecretLookup(SecretType.ServerSshHostPublicKey, ServerId(ID))

    val SECRET_LOOKUP = SecretLookup(SecretType.ServerApiSecret, ServerId(ID))

    val NETWORK_LOOKUP = HetznerNetworkLookup("internal")

    val NETWORK = HetznerNetwork("internal", "10.0.0.0/16")

    val SUBNET = HetznerSubnet("10.0.1.0/24", NETWORK_LOOKUP)

    val SUBNET_LOOKUP = HetznerSubnetLookup("10.0.1.0/24", NETWORK_LOOKUP)

    val HETZNER_SERVER = HetznerServer("web-1", HetznerLocation.nbg1, HetznerServerType.cx23, "#cloud-config")

    val HETZNER_SERVER_ON_SUBNET =
        HetznerServer(
            "web-1",
            HetznerLocation.nbg1,
            HetznerServerType.cx23,
            "#cloud-config",
            subnet = SUBNET_LOOKUP,
            privateIp = "10.0.1.5",
        )

    val HETZNER_SERVER_LOOKUP = HetznerServerLookup("web-1")

    val VOLUME = HetznerVolume("data", HetznerLocation.nbg1, ByteSize.fromGigabytes(10))

    val VOLUME_LOOKUP = HetznerVolumeLookup("data")

    val FIREWALL = HetznerFirewall("web", emptyList(), appliedToLabels = emptyMap())

    val FIREWALL_LOOKUP = HetznerFirewallLookup("web")

    val FLOATING_IP = HetznerFloatingIp("ingress", FloatingIpType.ipv4, HetznerLocation.nbg1)

    val FLOATING_IP_LOOKUP = HetznerFloatingIpLookup("ingress")

    val SSH_KEY = HetznerSSHKey("deploy", "ssh-ed25519 AAAA", emptyMap())

    val SSH_KEY_LOOKUP = HetznerSSHKeyLookup("deploy")

    val DNS_ZONE = HetznerDnsZone("example.com")

    val DNS_ZONE_LOOKUP = HetznerDnsZoneLookup("example.com")

    val DNS_RECORD = HetznerDnsRecord("www", DNS_ZONE_LOOKUP, emptyList(), emptyList())

    val DNS_RECORD_LOOKUP = HetznerDnsRecordLookup("www", DNS_ZONE_LOOKUP)

    val S3_BUCKET = AwsS3Bucket("tenant1-default", "eu-central-1")

    val S3_BUCKET_LOOKUP = AwsS3BucketLookup("tenant1-default")

    val IAM_USER = AwsIamUser("tenant1-default", AwsIamPolicies.bucketWritePolicy(S3_BUCKET.arn))

    val IAM_USER_LOOKUP = AwsIamUserLookup("tenant1-default")

    val LIBVIRT_VM =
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

    val LIBVIRT_VM_LOOKUP = LibvirtVmLookup("vm-1")

    val SERVER_ROLES = AnsibleRoles(HETZNER_SERVER_LOOKUP, SSH_PRIVATE_KEY, SSH_HOST_PUBLIC_KEY, "machine") { emptyList() }

    val SERVER_ROLES_LOOKUP = AnsibleRolesLookup("web-1-ansible-roles")
}
