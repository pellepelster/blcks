package de.solidblocks.cloud.backend.service

import de.solidblocks.base.ErrorCodes
import java.io.IOException
import java.io.InputStream
import java.util.jar.Manifest
import java.util.zip.ZipInputStream

/**
 * What an uploaded java-spring artifact turned out to be - and with it how to start it, which is
 * why selecting one and deploying it ask the same question of the same bytes.
 */
internal sealed interface JavaSpringFileType {
    /** A jar whose manifest names a `Main-Class` - a plain one or a Spring Boot fat jar. */
    data class Jar(
        val mainClass: String,
    ) : JavaSpringFileType

    /** A Gradle `distZip`: one top-level directory holding a start script and its jars. */
    data class Dist(
        /** The start script relative to the archive root, which is its path once unpacked. */
        val bin: String,
    ) : JavaSpringFileType

    /**
     * Nothing that can be started. [message] states what is wrong with the file, phrased to follow
     * its name, and [code] is the api error code that goes with it.
     */
    data class Error(
        val code: ErrorCodes,
        val message: String,
    ) : JavaSpringFileType
}

private const val MANIFEST_ENTRY = "META-INF/MANIFEST.MF"
private const val MAIN_CLASS = "Main-Class"

/**
 * Classifies [content] as one of the two shapes a java-spring service can run.
 *
 * A single pass: the cheap route to a zip's contents is its central directory, but that sits at the
 * end and needs a seekable file, which the blob store deliberately does not hand out. So entries are
 * read front-to-back and the answer is returned as soon as it is known - a jar's manifest is one of
 * the first entries, and Gradle writes `bin/` before `lib/`, so a runnable artifact is usually
 * recognised long before the whole archive has been read. Only a file that turns out to be
 * unrunnable is streamed in full.
 *
 * A distribution is recognised once a single top-level directory, a start script and a jar
 * directory have all been seen; entries after that cannot take the recognition back.
 */
internal fun detectFileType(content: InputStream): JavaSpringFileType {
    var sawEntry = false
    var root: String? = null
    var oneRoot = true
    var startScript: String? = null
    var libEntry = false

    try {
        ZipInputStream(content.buffered()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                sawEntry = true

                if (entry.name == MANIFEST_ENTRY && !entry.isDirectory) {
                    mainClass(zip)?.let { return JavaSpringFileType.Jar(it) }
                    continue
                }

                val segments = entry.name.split('/').filter { it.isNotEmpty() }
                if (segments.isEmpty()) continue

                if (root == null) root = segments.first()
                if (segments.first() != root) oneRoot = false

                // the start script carries no extension, so the `.bat` sibling alone does not count
                if (segments.size == 3 && segments[1] == "bin" && !segments[2].contains('.')) {
                    startScript = segments.joinToString("/")
                }
                if (segments.size >= 3 && segments[1] == "lib") libEntry = true

                if (oneRoot && libEntry) startScript?.let { return JavaSpringFileType.Dist(it) }
            }
        }
    } catch (_: IOException) {
        return notAnArchive()
    }

    return if (sawEntry) noEntryPoint() else notAnArchive()
}

private fun notAnArchive() = JavaSpringFileType.Error(ErrorCodes.INVALID_ARTIFACT, "is not a jar or zip archive")

private fun noEntryPoint() =
    JavaSpringFileType.Error(
        ErrorCodes.UNRUNNABLE_ARTIFACT,
        "names no Main-Class in its manifest and is not a distribution archive",
    )

/** A manifest that cannot be parsed names no main class, which is all this has to decide. */
private fun mainClass(content: InputStream): String? =
    runCatching { Manifest(content).mainAttributes.getValue(MAIN_CLASS) }
        .getOrNull()
        ?.takeIf { it.isNotBlank() }
