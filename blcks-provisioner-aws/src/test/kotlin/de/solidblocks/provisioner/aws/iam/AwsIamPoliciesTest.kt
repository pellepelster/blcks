package de.solidblocks.provisioner.aws.iam

import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Test

class AwsIamPoliciesTest {
    private val bucketArn = "arn:aws:s3:::a-bucket"

    @Test
    fun `bucketWritePolicy allows writing and listing the bucket it names`() {
        val policy = AwsIamPolicies.bucketWritePolicy(bucketArn)

        policy shouldContain "\"s3:PutObject\""
        policy shouldContain "\"s3:ListBucket\""
        policy shouldContain "\"$bucketArn\""
        policy shouldContain "\"$bucketArn/*\""
    }

    /** A writer of large objects writes them in parts, and abandons the parts of a failed upload. */
    @Test
    fun `bucketWritePolicy allows the multipart actions a large upload takes`() {
        val policy = AwsIamPolicies.bucketWritePolicy(bucketArn)

        policy shouldContain "\"s3:AbortMultipartUpload\""
        policy shouldContain "\"s3:ListMultipartUploadParts\""
        policy shouldContain "\"s3:ListBucketMultipartUploads\""
    }

    @Test
    fun `policiesEqual ignores formatting`() {
        val formatted =
            """
            {
              "Version": "2012-10-17"
            }
            """.trimIndent()

        AwsIamPolicies.policiesEqual(formatted, """{"Version":   "2012-10-17"}""") shouldBe true
    }

    @Test
    fun `policiesEqual reports a different policy as different`() {
        AwsIamPolicies.policiesEqual(
            AwsIamPolicies.bucketWritePolicy(bucketArn),
            AwsIamPolicies.bucketWritePolicy("arn:aws:s3:::another-bucket"),
        ) shouldBe false
    }

    @Test
    fun `policiesEqual compares a policy that is not json as the text it is`() {
        AwsIamPolicies.policiesEqual("not json", "not json") shouldBe true
        AwsIamPolicies.policiesEqual("not json", "also not json") shouldBe false
    }
}
