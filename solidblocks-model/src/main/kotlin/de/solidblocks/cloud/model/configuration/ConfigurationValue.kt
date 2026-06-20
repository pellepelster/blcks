package de.solidblocks.cloud.model.configuration

fun List<ConfigurationValue>.getConfigValue(name: String): ConfigurationValue? = this.singleOrNull { it.name == name }

data class ConfigurationValue(
    val name: String?,
    val value: String?,
    val children: List<ConfigurationValue>,
    val version: Int = 0,
)
