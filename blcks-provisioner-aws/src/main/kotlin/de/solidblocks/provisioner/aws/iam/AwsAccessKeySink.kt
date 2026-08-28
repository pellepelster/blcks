package de.solidblocks.provisioner.aws.iam

fun interface AwsAccessKeySink {
    fun store(
        userName: String,
        accessKeyId: String,
        secretAccessKey: String,
    )
}
