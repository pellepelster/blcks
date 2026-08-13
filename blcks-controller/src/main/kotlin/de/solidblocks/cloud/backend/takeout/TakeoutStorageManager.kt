package de.solidblocks.cloud.backend.takeout

import de.solidblocks.cloud.model.ModelConstants
import de.solidblocks.cloud.model.entities.TakeoutId
import de.solidblocks.cloud.model.entities.TenantResourceId
import de.solidblocks.s3.S3Properties
import io.github.oshai.kotlinlogging.KotlinLogging
import org.springframework.stereotype.Component
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.DigestInputStream
import java.security.MessageDigest

/**
 * Owns the archives on disk. They live beside a tenant's service data rather than in a
 * root of their own, at `tenants/<tenant resource id>/takeouts/<takeout id>.zip`, which
 * buys two things: the tenant wipe already deletes the whole `tenants/<id>` subtree, so a
 * takeout cannot outlive its tenant, and the path is outside the `s3-data/data` tree caddy
 * serves, so an archive is never reachable without going through the authenticated API.
 */
@Component
class TakeoutStorageManager(
    private val s3Properties: S3Properties,
) {
    private val logger = KotlinLogging.logger {}

    /**
     * Creates the tenant's takeout directory and returns the path to write to. Written
     * under a `.tmp-` name in the final directory, so publishing is a rename on the same
     * filesystem and a half-written archive is never mistaken for a finished one.
     */
    fun prepare(
        tenant: TenantResourceId,
        id: TakeoutId,
    ): Path {
        val directory = directory(tenant)
        Files.createDirectories(directory)
        return directory.resolve(".tmp-${id.uuid}.zip")
    }

    /**
     * Moves the written archive into place and returns its path relative to the storage
     * root, which is what the row stores — an absolute path in the database would break
     * the moment the volume is mounted somewhere else.
     */
    fun publish(
        work: Path,
        tenant: TenantResourceId,
        id: TakeoutId,
    ): String {
        val target = file(tenant, id)
        Files.move(work, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        return root().relativize(target).toString()
    }

    /** The absolute path of a stored archive; [relative] comes from the database. */
    fun resolve(relative: String): Path {
        val resolved = root().resolve(relative).normalize()
        require(resolved.startsWith(root()) && resolved != root()) {
            "takeout path '$relative' escapes the storage root"
        }
        return resolved
    }

    fun exists(relative: String) = Files.isRegularFile(resolve(relative))

    fun size(relative: String) = Files.size(resolve(relative))

    /** Hex sha256 of a stored archive, streamed so the file is never held in memory. */
    fun sha256(relative: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        DigestInputStream(Files.newInputStream(resolve(relative)), digest).use { stream ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (stream.read(buffer) != -1) {
                // reading is what updates the digest
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun delete(relative: String) {
        Files.deleteIfExists(resolve(relative))
    }

    /** Removes a leftover work file; a failure here must not mask the failure that caused it. */
    fun deleteQuietly(path: Path?) {
        path ?: return
        runCatching { Files.deleteIfExists(path) }
            .onFailure { logger.warn(it) { "could not remove the partial takeout '$path'" } }
    }

    private fun root() = Path.of(s3Properties.dataDir).normalize().toAbsolutePath()

    private fun directory(tenant: TenantResourceId): Path {
        val directory = root().resolve(ModelConstants.tenantDataDir(tenant.id)).resolve(TAKEOUTS_DIRECTORY).normalize()
        require(directory.startsWith(root()) && directory != root()) {
            "takeout directory for '${tenant.id}' escapes the storage root"
        }
        return directory
    }

    private fun file(
        tenant: TenantResourceId,
        id: TakeoutId,
    ) = directory(tenant).resolve("${id.uuid}.zip")

    companion object {
        /** Sibling of `services/`, deliberately outside the tree caddy serves. */
        const val TAKEOUTS_DIRECTORY = "takeouts"
    }
}
