package de.solidblocks.cloud.model.artifacts

enum class ArtifactFormat {
    JAR,

    DIST,
    ;

    val columnValue get() = name.lowercase()

    companion object {
        fun fromColumn(value: String): ArtifactFormat =
            entries.singleOrNull { it.columnValue == value }
                ?: throw IllegalArgumentException("unknown artifact format '$value'")
    }
}

data class ArtifactInspection(
    val format: ArtifactFormat,
    val entryPoint: String,
)
