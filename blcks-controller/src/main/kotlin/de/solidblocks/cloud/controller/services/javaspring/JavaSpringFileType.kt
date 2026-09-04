package de.solidblocks.cloud.controller.services.javaspring

import de.solidblocks.base.ErrorCodes
import java.io.IOException
import java.io.InputStream
import java.util.jar.Manifest
import java.util.zip.ZipInputStream

internal sealed interface JavaSpringFileType {
    data class Jar(
        val mainClass: String,
    ) : JavaSpringFileType

    data class Dist(
        val bin: String,
    ) : JavaSpringFileType

    data class Error(
        val code: ErrorCodes,
        val message: String,
    ) : JavaSpringFileType
}

private const val MANIFEST_ENTRY = "META-INF/MANIFEST.MF"
private const val MAIN_CLASS = "Main-Class"

/** A path segment the unit can carry: letters, digits, dot, underscore and dash. */
private val SAFE_SEGMENT = Regex("[A-Za-z0-9._-]+")

/**
 * Whether [segments] name the start script of a distribution, `<root>/bin/<name>`.
 *
 * The archive comes from the tenant, and the path becomes the `ExecStart` of the service's
 * systemd unit as it stands. So a segment that would leave `/opt/<id>` (`..`), or that systemd
 * would read as a further argument (a space) or as a specifier (`%`), names no start script -
 * the archive is then reported as unrunnable rather than deployed.
 */
private fun isUsableStartScript(segments: List<String>) =
    segments.size == 3 &&
        segments[1] == "bin" &&
        !segments[2].contains('.') &&
        ".." !in segments &&
        segments.all { it.matches(SAFE_SEGMENT) }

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

                if (isUsableStartScript(segments)) {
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

private fun mainClass(content: InputStream): String? =
    runCatching { Manifest(content).mainAttributes.getValue(MAIN_CLASS) }
        .getOrNull()
        ?.takeIf { it.isNotBlank() }
