package de.solidblocks.cloud.backend.syft.model

import de.solidblocks.cloud.backend.model.NamedResourceReferenceResponse
import de.solidblocks.cloud.backend.syft.SbomPackageEntry

data class ServerSbomPackageResponse(
    val id: String,
    val server: NamedResourceReferenceResponse,
    val reportCreated: String,
    val name: String,
    val version: String?,
    val kind: String?,
    val purl: String?,
    val licenses: List<String>,
    val supplier: String?,
    val description: String?,
    val homepage: String?,
)

fun SbomPackageEntry.toResponse() =
    ServerSbomPackageResponse(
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
