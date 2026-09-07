package de.solidblocks.provisioner.aws.iam

import kotlinx.serialization.json.Json

/**
 * The inline policies an IAM user of this platform is given. Here rather than at the call site that
 * creates the user, so what a write secret may do is one answer read in one place.
 */
object AwsIamPolicies {
    /**
     * Read and write access to one bucket and nothing else: the objects in it, and listing the
     * bucket, because a client that cannot list cannot find what it wrote. The bucket arn appears
     * twice, for the bucket and for the objects under it, which S3 treats as different resources.
     *
     * The multipart actions are here because a client writes a large object in parts. `PutObject`
     * covers uploading and completing them, but abandoning a failed upload and finding earlier
     * abandoned ones are actions of their own; pgBackRest needs both.
     */
    fun bucketWritePolicy(bucketArn: String) =
        """
        {
          "Version": "2012-10-17",
          "Statement": [
            {
              "Effect": "Allow",
              "Action": [
                "s3:GetObject",
                "s3:PutObject",
                "s3:DeleteObject",
                "s3:ListBucket",
                "s3:GetBucketLocation",
                "s3:AbortMultipartUpload",
                "s3:ListMultipartUploadParts",
                "s3:ListBucketMultipartUploads"
              ],
              "Resource": ["$bucketArn", "$bucketArn/*"]
            }
          ]
        }
        """.trimIndent()

    /**
     * Both policies as the same json, so indentation or a line break is not read as a change. A
     * policy AWS cannot parse is compared as text, so the diff reports a change every run and the
     * apply fails on the same policy.
     */
    fun policiesEqual(
        a: String,
        b: String,
    ) = normalizePolicy(a) == normalizePolicy(b)

    fun normalizePolicy(policy: String) = runCatching { Json.parseToJsonElement(policy).toString() }.getOrDefault(policy)
}
