package de.solidblocks.cloud.model.artifacts

/**
 * The shape of an artifact's bytes, stored on the row as the lower-cased [name] so a reader does
 * not open the blob to find out. Which formats a type accepts is the owning service type's
 * business; the model only names them.
 */
enum class ArtifactFormat {
    /** An executable jar with a `Main-Class` in its manifest. */
    JAR,

    /** A distribution archive, `<root>/bin/<name>` over `<root>/lib/`. */
    DIST,
    ;

    /** The column value. */
    val columnValue get() = name.lowercase()

    companion object {
        fun fromColumn(value: String): ArtifactFormat =
            entries.singleOrNull { it.columnValue == value }
                ?: throw IllegalArgumentException("unknown artifact format '$value'")
    }
}

/**
 * What one look at an artifact's bytes found: the [format] and what it starts with - the main
 * class of a jar, the start script of a distribution. Written once, at upload or on the first read
 * of a row stored before the columns existed.
 */
data class ArtifactInspection(
    val format: ArtifactFormat,
    val entryPoint: String,
)
