package de.solidblocks.provisioner.aws.iam

import kotlinx.serialization.json.Json

/**
 * The inline policies an IAM user of this platform is given. Written here rather than at the call
 * site that creates the user, so what a "write" credential is allowed to do is one answer for
 * everything asking for one, and can be read in one place.
 */
object AwsIamPolicies {
    /**
     * Read and write access to one bucket and nothing else: the objects in it, and listing the
     * bucket itself - a client that cannot list cannot find what it wrote. The bucket arn appears
     * twice on purpose, once for the bucket and once for the objects under it, because S3 treats
     * the two as different resources.
     *
     * The multipart actions are here because a client that writes large objects writes them in
     * parts: `PutObject` covers uploading and completing the parts, but abandoning an upload that
     * failed half way, and finding the ones abandoned before, are actions of their own. Without
     * them a writer of small objects works and a writer of large ones fails part of the way in -
     * pgBackRest, which uploads every backup file over its chunk size this way.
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
     * Both policies as the same json, so indentation or a line break is not read as a change.
     * A policy AWS cannot parse is compared as the text it is - the diff then reports a change
     * every run, which is the loud answer, and the apply that follows fails on the same policy.
     */
    fun policiesEqual(
        a: String,
        b: String,
    ) = normalizePolicy(a) == normalizePolicy(b)

    fun normalizePolicy(policy: String) = runCatching { Json.parseToJsonElement(policy).toString() }.getOrDefault(policy)
}
