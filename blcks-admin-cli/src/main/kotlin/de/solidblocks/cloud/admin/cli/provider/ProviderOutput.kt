package de.solidblocks.cloud.admin.cli.provider

/**
 * How the provider commands print one provider. The description is optional, so it is left off the
 * line when the provider has none rather than printed as an empty column.
 */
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
