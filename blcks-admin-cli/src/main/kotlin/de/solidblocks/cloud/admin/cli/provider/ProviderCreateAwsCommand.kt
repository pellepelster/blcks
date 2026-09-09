package de.solidblocks.cloud.admin.cli.provider

import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.requireObject
import com.github.ajalt.clikt.parameters.options.option
import com.github.ajalt.clikt.parameters.options.required
import de.solidblocks.cloud.admin.cli.CliContext
import de.solidblocks.cloud.admin.cli.api.model.CreateAwsProviderRequest
import de.solidblocks.cloud.admin.cli.callApi

class ProviderCreateAwsCommand :
    CliktCommand(
        name = "create-aws",
        help = "Create an aws provider together with its account credentials",
    ) {
    private val context by requireObject<CliContext>()

    private val name by option("--name", help = "Provider name").required()

    // Taken from the environment by default so the credentials never show up in the process
    // list of whoever runs this - the same variables the aws cli itself reads.
    private val accessKeyId by option(
        "--access-key-id",
        envvar = "AWS_ACCESS_KEY_ID",
        help = "AWS access key id (defaults to the AWS_ACCESS_KEY_ID environment variable)",
    ).required()

    private val secretAccessKey by option(
        "--secret-access-key",
        envvar = "AWS_SECRET_ACCESS_KEY",
        help = "AWS secret access key (defaults to the AWS_SECRET_ACCESS_KEY environment variable)",
    ).required()

    // Optional: a provider with none is labelled by its name alone in the console.
    private val description by option("--description", help = "What the console shows for this provider")

    override fun run() {
        val response =
            callApi {
                context.api.awsProvider.adminCreateAwsProvider(
                    CreateAwsProviderRequest(
                        name = name,
                        accessKeyId = accessKeyId,
                        secretAccessKey = secretAccessKey,
                        description = description,
                    ),
                )
            }
        echo(providerCreated(response.name, response.type, response.description))
    }
}
