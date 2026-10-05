package de.solidblocks.cloud.admin.cli.provider

fun providerLine(
    name: String,
    type: String,
    description: String?,
): String = listOfNotNull(name, type, description).joinToString("  ")

fun providerCreated(
    name: String,
    type: String,
    description: String?,
): String {
    val created = "created provider '$name' ($type)"
    return if (description == null) created else "$created: $description"
}
