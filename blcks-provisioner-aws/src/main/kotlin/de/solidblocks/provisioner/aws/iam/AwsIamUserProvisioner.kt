package de.solidblocks.provisioner.aws.iam

import aws.sdk.kotlin.runtime.auth.credentials.StaticCredentialsProvider
import aws.sdk.kotlin.services.iam.IamClient
import aws.sdk.kotlin.services.iam.model.CreateAccessKeyRequest
import aws.sdk.kotlin.services.iam.model.CreateUserRequest
import aws.sdk.kotlin.services.iam.model.DeleteAccessKeyRequest
import aws.sdk.kotlin.services.iam.model.DeleteUserPolicyRequest
import aws.sdk.kotlin.services.iam.model.DeleteUserRequest
import aws.sdk.kotlin.services.iam.model.GetUserPolicyRequest
import aws.sdk.kotlin.services.iam.model.GetUserRequest
import aws.sdk.kotlin.services.iam.model.ListAccessKeysRequest
import aws.sdk.kotlin.services.iam.model.ListUserPoliciesRequest
import aws.sdk.kotlin.services.iam.model.ListUserTagsRequest
import aws.sdk.kotlin.services.iam.model.NoSuchEntityException
import aws.sdk.kotlin.services.iam.model.PutUserPolicyRequest
import aws.sdk.kotlin.services.iam.model.Tag
import aws.sdk.kotlin.services.iam.model.TagUserRequest
import aws.sdk.kotlin.services.iam.model.UntagUserRequest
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
import de.solidblocks.cloud.api.attribute
import de.solidblocks.cloud.api.diff.ResourceDiff
import de.solidblocks.cloud.api.diff.ResourceDiffItem
import de.solidblocks.cloud.api.diff.ResourceDiffStatus.has_changes
import de.solidblocks.cloud.api.diff.ResourceDiffStatus.missing
import de.solidblocks.cloud.api.diff.ResourceDiffStatus.up_to_date
import de.solidblocks.cloud.api.diff.createLabelDiff
import de.solidblocks.provisioner.aws.iam.AwsIamPolicies.normalizePolicy
import de.solidblocks.provisioner.aws.iam.AwsIamPolicies.policiesEqual
import io.github.oshai.kotlinlogging.KotlinLogging
import java.net.URLDecoder
import kotlin.reflect.KClass

class AwsIamUserProvisioner(
    private val accessKeyId: String,
    private val secretAccessKey: String,
) : ResourceLookupProvider<AwsIamUserLookup, AwsIamUserRuntime>,
    ResourceProvisioner<AwsIamUser, AwsIamUserRuntime, AwsIamUserLookup>,
    DestroyableResourceProvisioner<AwsIamUserLookup> {
    private val logger = KotlinLogging.logger {}

    override suspend fun lookup(
        lookup: AwsIamUserLookup,
        context: ProvisionerLookupContext,
    ): AwsIamUserRuntime? =
        iamClient().use { client ->
            val user =
                try {
                    client.getUser(GetUserRequest { userName = lookup.name }).user ?: return null
                } catch (e: NoSuchEntityException) {
                    return null
                }

            val inlinePolicy =
                try {
                    val encoded =
                        client
                            .getUserPolicy(
                                GetUserPolicyRequest {
                                    userName = lookup.name
                                    // the policy of a user carries the user's name
                                    policyName = lookup.name
                                },
                            ).policyDocument
                    // IAM returns the policy url encoded, the diff compares it to the one the
                    // resource carries as plain json
                    URLDecoder.decode(encoded, Charsets.UTF_8)
                } catch (e: NoSuchEntityException) {
                    ""
                }

            AwsIamUserRuntime(user.userName, user.arn, inlinePolicy, client.userTags(lookup.name))
        }

    override suspend fun diff(
        resource: AwsIamUser,
        context: ProvisionerDiffContext,
    ): Result<ResourceDiff> {
        val runtime = lookup(resource.asLookup(), context) ?: return Success(ResourceDiff(resource, missing))

        val policyChanges =
            if (policiesEqual(resource.inlinePolicy, runtime.inlinePolicy)) {
                emptyList()
            } else {
                listOf(
                    ResourceDiffItem(
                        "policy",
                        changed = true,
                        expectedValue = normalizePolicy(resource.inlinePolicy),
                        actualValue = normalizePolicy(runtime.inlinePolicy),
                    ),
                )
            }

        // A resource that declares no tags manages none, so what the user carries is somebody
        // else's and is not drift. The apply leaves those alone for the same reason.
        val changes =
            policyChanges + if (resource.labels.isEmpty()) emptyList() else createLabelDiff(resource, runtime)

        return Success(
            if (changes.isEmpty()) {
                ResourceDiff(resource, up_to_date)
            } else {
                ResourceDiff(resource, has_changes, changes = changes)
            },
        )
    }

    override suspend fun apply(
        resource: AwsIamUser,
        context: ProvisionerApplyContext,
    ): Result<AwsIamUserRuntime> =
        iamClient().use { client ->
            val exists =
                try {
                    client.getUser(GetUserRequest { userName = resource.name })
                    true
                } catch (e: NoSuchEntityException) {
                    false
                }

            if (!exists) {
                val sink =
                    context.attribute<AwsAccessKeySink>()
                        ?: return@use Error("no access key sink for ${resource.logText()}, refusing to create a key nobody can read")

                logger.info { "creating ${resource.logText()}" }
                client.createUser(CreateUserRequest { userName = resource.name })

                val accessKey =
                    client
                        .createAccessKey(CreateAccessKeyRequest { userName = resource.name })
                        .accessKey
                        ?: return@use Error("no access key returned for ${resource.logText()}")

                sink.store(resource.name, accessKey.accessKeyId, accessKey.secretAccessKey)
            }

            // Applied on every run like the policy below. The declared set is the whole set: a
            // key the user carries that the resource does not declare is removed, so a tag can be
            // taken back by taking it out of the declaration. A resource that declares nothing
            // manages nothing and leaves the user's tags as they are.
            if (resource.labels.isNotEmpty()) {
                val live = client.userTags(resource.name)

                val obsolete = live.keys - resource.labels.keys
                if (obsolete.isNotEmpty()) {
                    client.untagUser(
                        UntagUserRequest {
                            userName = resource.name
                            tagKeys = obsolete.toList()
                        },
                    )
                }

                client.tagUser(
                    TagUserRequest {
                        userName = resource.name
                        tags =
                            resource.labels.map {
                                Tag {
                                    key = it.key
                                    value = it.value
                                }
                            }
                    },
                )
            }

            logger.info { "updating inline policy '${resource.policyName}' of ${resource.logText()}" }
            client.putUserPolicy(
                PutUserPolicyRequest {
                    userName = resource.name
                    policyName = resource.policyName
                    policyDocument = resource.inlinePolicy
                },
            )

            lookup(resource.asLookup(), context)?.let { Success(it) }
                ?: Error("error applying ${resource.logText()}")
        }

    /**
     * A user with a policy or an access key still on it cannot be deleted, so both go first.
     * Every key is deleted, not only the one this provisioner created: a key added by hand is
     * still a way into the account this user's policy opens.
     */
    override suspend fun destroy(
        lookup: AwsIamUserLookup,
        context: ProvisionerDestroyContext,
    ): Boolean {
        iamClient().use { client ->
            try {
                client
                    .listUserPolicies(
                        ListUserPoliciesRequest {
                            userName = lookup.name
                        },
                    ).policyNames
                    .forEach { policy ->
                        client.deleteUserPolicy(
                            DeleteUserPolicyRequest {
                                userName = lookup.name
                                policyName = policy
                            },
                        )
                    }

                client
                    .listAccessKeys(
                        ListAccessKeysRequest {
                            userName = lookup.name
                        },
                    ).accessKeyMetadata
                    .forEach { key ->
                        client.deleteAccessKey(
                            DeleteAccessKeyRequest {
                                userName = lookup.name
                                accessKeyId = key.accessKeyId
                            },
                        )
                    }

                logger.info { "deleting ${lookup.logText()}" }
                client.deleteUser(DeleteUserRequest { userName = lookup.name })
            } catch (e: NoSuchEntityException) {
                return false
            }
        }

        return true
    }

    /** The tags of a user, as a map. IAM answers with an empty list for a user that has none. */
    private suspend fun IamClient.userTags(name: String) =
        listUserTags(ListUserTagsRequest { userName = name })
            .tags
            .associate { it.key to it.value }

    private fun iamClient() =
        IamClient {
            region = IAM_REGION
            credentialsProvider =
                StaticCredentialsProvider {
                    accessKeyId = this@AwsIamUserProvisioner.accessKeyId
                    secretAccessKey = this@AwsIamUserProvisioner.secretAccessKey
                }
        }

    override val supportedLookupType: KClass<*> = AwsIamUserLookup::class

    override val supportedResourceType: KClass<*> = AwsIamUser::class

    companion object {
        private const val IAM_REGION = "us-east-1"
    }
}
