package de.solidblocks.cloud.backend.service

import java.io.IOException
import java.io.InputStream
import java.util.jar.Manifest
import java.util.zip.ZipInputStream

/** What an uploaded java-spring artifact turned out to be. */
internal enum class JavaSpringArtifactLayout {
    /** A jar whose manifest names a `Main-Class` - a plain one or a Spring Boot fat jar. */
    ExecutableJar,

    /** A Gradle `distZip`: one top-level directory holding a start script and its jars. */
    Distribution,

    /** An archive, but nothing in it says how to start it. */
    NoEntryPoint,

    /** Not a zip at all, or one with no entries. */
    NotAnArchive,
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
internal fun javaSpringArtifactLayout(content: InputStream): JavaSpringArtifactLayout {
    var sawEntry = false
    var root: String? = null
    var oneRoot = true
    var startScript = false
    var libEntry = false

    try {
        ZipInputStream(content.buffered()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                sawEntry = true

                if (entry.name == MANIFEST_ENTRY && !entry.isDirectory) {
                    if (mainClass(zip) != null) return JavaSpringArtifactLayout.ExecutableJar
                    continue
                }

                val segments = entry.name.split('/').filter { it.isNotEmpty() }
                if (segments.isEmpty()) continue

                if (root == null) root = segments.first()
                if (segments.first() != root) oneRoot = false

                // the start script carries no extension, so the `.bat` sibling alone does not count
                if (segments.size == 3 && segments[1] == "bin" && !segments[2].contains('.')) startScript = true
                if (segments.size >= 3 && segments[1] == "lib") libEntry = true

                if (oneRoot && startScript && libEntry) return JavaSpringArtifactLayout.Distribution
            }
        }
    } catch (_: IOException) {
        return JavaSpringArtifactLayout.NotAnArchive
    }

    return if (sawEntry) JavaSpringArtifactLayout.NoEntryPoint else JavaSpringArtifactLayout.NotAnArchive
}

/** A manifest that cannot be parsed names no main class, which is all this has to decide. */
private fun mainClass(content: InputStream): String? =
    runCatching { Manifest(content).mainAttributes.getValue(MAIN_CLASS) }
        .getOrNull()
        ?.takeIf { it.isNotBlank() }
