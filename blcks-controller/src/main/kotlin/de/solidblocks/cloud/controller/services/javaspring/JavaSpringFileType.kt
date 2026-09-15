package de.solidblocks.cloud.controller.services.javaspring

import de.solidblocks.base.ErrorCodes
import de.solidblocks.cloud.model.artifacts.ArtifactFormat
import de.solidblocks.cloud.model.artifacts.ArtifactInspection
import java.io.ByteArrayInputStream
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

/** What the row keeps of a usable archive; null for one the role could not start. */
internal fun JavaSpringFileType.toInspection(): ArtifactInspection? =
    when (this) {
        is JavaSpringFileType.Jar -> ArtifactInspection(ArtifactFormat.JAR, mainClass)
        is JavaSpringFileType.Dist -> ArtifactInspection(ArtifactFormat.DIST, bin)
        is JavaSpringFileType.Error -> null
    }

/** The reverse of [toInspection]: a row's account of the bytes, as the role reads it. */
internal fun ArtifactInspection.toFileType(): JavaSpringFileType =
    when (format) {
        ArtifactFormat.JAR -> JavaSpringFileType.Jar(entryPoint)
        ArtifactFormat.DIST -> JavaSpringFileType.Dist(entryPoint)
    }

private const val MANIFEST_ENTRY = "META-INF/MANIFEST.MF"
private const val MAIN_CLASS = "Main-Class"

/**
 * The most bytes of the manifest that are read. A real manifest is a few kilobytes, a Spring Boot
 * one stays well under 64 KiB. The archive comes from the tenant, and deflate packs a manifest of
 * many gigabytes into the upload cap, so the read stops here and a larger manifest is refused.
 */
private const val MAX_MANIFEST_BYTES = 256 * 1024

/** A path segment the unit can carry: letters, digits, dot, underscore and dash. */
private val SAFE_SEGMENT = Regex("[A-Za-z0-9._-]+")

/**
 * Whether [segments] name the start script of a distribution, `<root>/bin/<name>`.
 *
 * The archive comes from the tenant and the path becomes the `ExecStart` of the systemd unit as it
 * stands. A segment that would leave `/opt/<id>` (`..`), or that systemd reads as an argument (a
 * space) or a specifier (`%`), names no start script, and the archive is reported as unrunnable.
 */
private fun isUsableStartScript(segments: List<String>) =
    segments.size == 3 &&
        segments[1] == "bin" &&
        !segments[2].contains('.') &&
        ".." !in segments &&
        segments.all { it.matches(SAFE_SEGMENT) }

/**
 * What the archive at [content] is: an executable jar, a distribution, or neither.
 *
 * Every entry is read by its header only. The manifest is the one entry whose content is
 * inflated, and that read stops at [MAX_MANIFEST_BYTES], so no entry of a tenant archive
 * is held in memory without bound.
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
                    // return, not continue: moving on would inflate and discard the rest of the entry
                    val manifest = zip.readNBytes(MAX_MANIFEST_BYTES + 1)
                    if (manifest.size > MAX_MANIFEST_BYTES) return manifestTooLarge()
                    mainClass(manifest)?.let { return JavaSpringFileType.Jar(it) }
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

private fun manifestTooLarge() =
    JavaSpringFileType.Error(
        ErrorCodes.UNRUNNABLE_ARTIFACT,
        "has a manifest larger than ${MAX_MANIFEST_BYTES / 1024} KiB",
    )

/** The `Main-Class` of [manifest], or null when it has none or does not parse. */
private fun mainClass(manifest: ByteArray): String? =
    try {
        Manifest(ByteArrayInputStream(manifest)).mainAttributes.getValue(MAIN_CLASS)?.takeIf { it.isNotBlank() }
    } catch (_: IOException) {
        null
    }
