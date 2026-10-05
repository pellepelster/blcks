package de.solidblocks.provisioner.aws.iam

import kotlinx.serialization.json.Json

object AwsIamPolicies {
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

    fun policiesEqual(
        a: String,
        b: String,
    ) = normalizePolicy(a) == normalizePolicy(b)

    fun normalizePolicy(policy: String) = runCatching { Json.parseToJsonElement(policy).toString() }.getOrDefault(policy)
}
