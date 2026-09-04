package de.solidblocks.cloud.backend.syft.model

import de.solidblocks.cloud.backend.model.NamedResourceReferenceResponse
import de.solidblocks.cloud.backend.syft.SbomPackageEntry
import de.solidblocks.cloud.backend.syft.SbomPackagePage

/** A window into the packages, and how many match, so a reader can page through them. */
data class ServerSbomPackagePageResponse(
    val entries: List<ServerSbomPackageResponse>,
    /** How many packages match the search, not how many are in this window. */
    val total: Int,
    /** The 0-based page this window is. */
    val page: Int,
    /** How many entries a page holds; never more than 25. */
    val pageSize: Int,
)

/**
 * One package a machine has installed, as the machine's newest SBOM reports it.
 *
 * The fields are the ones both SBOM formats can say, so a row reads the same whichever format the
 * machine posted last. A field is null or empty where the document does not hold it.
 */
data class ServerSbomPackageResponse(
    /**
     * What identifies this row in its page, so a table can track it.
     *
     * Built from the machine and from what names the package in its document. It is stable while
     * the machine reports the same scan, and says nothing beyond that - do not parse it.
     */
    val id: String,
    /** The machine that has the package installed. */
    val server: NamedResourceReferenceResponse,
    /** When the scan this package was read from was made, as the document itself says. */
    val reportCreated: String,
    /** The name of the package, for example `openssl`. */
    val name: String,
    val version: String?,
    /** What kind of thing the package is, for example `LIBRARY`. */
    val kind: String?,
    /** The package URL, for example `pkg:deb/debian/openssl@3.5.4-1`. */
    val purl: String?,
    /** The licenses, as SPDX identifiers, expressions, or the names of licenses that have none. */
    val licenses: List<String>,
    /** Who ships the package. */
    val supplier: String?,
    /** What the package is. */
    val description: String?,
    val homepage: String?,
)

fun SbomPackagePage.toResponse() =
    ServerSbomPackagePageResponse(
        entries = entries.map { it.toResponse() },
        total = total,
        page = page,
        pageSize = pageSize,
    )

fun SbomPackageEntry.toResponse() =
    ServerSbomPackageResponse(
        // the document's own reference is unique inside that document, so the machine and it are
        // enough; a document that names no reference falls back to what makes the package the same
        // package in a second scan, plus the version
        id =
            "${server.id.uuid}:" +
                (sbomPackage.reference ?: "${sbomPackage.identity.value}@${sbomPackage.version ?: ""}"),
        server =
            NamedResourceReferenceResponse(
                id = server.id.uuid.toString(),
                resourceId = server.resourceId.id,
                name = server.name.name,
            ),
        reportCreated = reportCreated.toString(),
        name = sbomPackage.name,
        version = sbomPackage.version,
        kind = sbomPackage.kind?.name,
        purl = sbomPackage.purl?.value,
        licenses = sbomPackage.licenses,
        supplier = sbomPackage.supplier,
        description = sbomPackage.description,
        homepage = sbomPackage.homepage,
    )
