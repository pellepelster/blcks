package de.solidblocks.cloud.controller.providers.aws

import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties(prefix = "solidblocks.aws")
class SolidblocksAwsConfiguration(
    val region: String = "eu-central-1",
) {
    init {
        require(region.isNotBlank()) { "solidblocks.aws.region must not be blank" }
    }
}
