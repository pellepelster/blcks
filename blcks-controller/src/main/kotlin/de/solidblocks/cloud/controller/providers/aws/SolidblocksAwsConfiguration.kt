package de.solidblocks.cloud.controller.providers.aws

import org.springframework.boot.context.properties.ConfigurationProperties

/**
 * Where the buckets this controller creates are put. One region for the whole installation rather
 * than one per provider, because the providers table carries a name and a type and nothing else -
 * a region column is what this turns into once a second region is really needed.
 */
@ConfigurationProperties(prefix = "solidblocks.aws")
class SolidblocksAwsConfiguration(
    val region: String = "eu-central-1",
) {
    init {
        require(region.isNotBlank()) { "solidblocks.aws.region must not be blank" }
    }
}
