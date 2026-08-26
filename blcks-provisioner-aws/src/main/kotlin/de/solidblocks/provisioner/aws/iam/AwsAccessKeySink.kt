package de.solidblocks.provisioner.aws.iam

/**
 * Where the access key AWS mints for a new IAM user is kept. AWS hands out the secret half of a
 * key exactly once, at creation, and never again - so whoever runs the provisioner has to be
 * ready to take it before the user is created, and the provisioner refuses to create one without
 * a sink rather than mint a credential nobody can ever read.
 *
 * Handed to the run as an attribute rather than to the provisioner as configuration: which
 * environment the key belongs to is a property of the run, and the provisioners stay stateless.
 */
fun interface AwsAccessKeySink {
    fun store(
        userName: String,
        accessKeyId: String,
        secretAccessKey: String,
    )
}
