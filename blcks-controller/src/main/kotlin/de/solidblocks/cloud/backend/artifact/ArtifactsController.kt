package de.solidblocks.cloud.backend.artifact

import de.solidblocks.base.entities.ArtifactId
import de.solidblocks.base.entities.ServiceId
import de.solidblocks.cloud.backend.artifact.model.ArtifactResponse
import de.solidblocks.cloud.backend.artifact.model.toResponse
import de.solidblocks.cloud.backend.download.blobDownload
import de.solidblocks.cloud.backend.log.ActivityLogService
import de.solidblocks.cloud.backend.model.PagedResponse
import de.solidblocks.cloud.backend.model.Paging
import de.solidblocks.cloud.backend.model.ValidationErrorResponse
import de.solidblocks.cloud.backend.model.toPagedResponse
import de.solidblocks.cloud.backend.security.SolidblocksJwtPrincipal
import de.solidblocks.cloud.controller.service.ServiceManager
import de.solidblocks.cloud.controller.service.ServiceManagerRegistry
import de.solidblocks.cloud.controller.service.ServiceService
import de.solidblocks.cloud.controller.service.model.ArtifactConfigurationOption
import de.solidblocks.cloud.controller.service.model.artifactOptions
import de.solidblocks.cloud.model.artifacts.ArtifactType
import de.solidblocks.cloud.model.log.ActivityLogSeverity
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.services.ServiceEntity
import de.solidblocks.core.artifact.ArtifactService
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.media.Content
import io.swagger.v3.oas.annotations.media.Schema
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.responses.ApiResponses
import org.springframework.core.io.Resource
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RequestPart
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.multipart.MultipartFile
import org.springframework.web.server.ResponseStatusException
import java.util.UUID

@RestController
@RequestMapping("/api/v1", produces = [MediaType.APPLICATION_JSON_VALUE])
class ArtifactsController(
    private val artifactService: ArtifactService,
    private val serviceService: ServiceService,
    private val serviceManagerRegistry: ServiceManagerRegistry,
    private val activityLogService: ActivityLogService,
    private val uploadRateLimiter: ArtifactUploadRateLimiter,
) {
    fun checkUploadRequest(
        principal: SolidblocksJwtPrincipal,
        id: UUID,
        name: String,
        contentLength: Long,
    ) {
        val service = service(ServiceId(id), principal.permissions())
        val option = declaredOption(service, name)

        uploadRateLimiter.checkRequest(principal.tenant)

        if (contentLength < 0) {
            throw ResponseStatusException(HttpStatus.LENGTH_REQUIRED, "an upload must declare its Content-Length")
        }
        option.maxSizeBytes?.let { max ->
            if (contentLength > max + MULTIPART_OVERHEAD_BYTES) {
                throw tooLarge(max)
            }
        }
    }

    @Operation(operationId = "uploadServiceArtifact")
    @PostMapping(
        value = ["/services/{id}/artifacts/{name}"],
        consumes = [MediaType.MULTIPART_FORM_DATA_VALUE],
    )
    @ResponseStatus(HttpStatus.CREATED)
    @ApiResponses(
        ApiResponse(responseCode = "201", description = "Stored as a new generation"),
        ApiResponse(
            responseCode = "400",
            description = "The service type does not take this artifact, or the file is unusable",
            content = [Content(schema = Schema(implementation = ValidationErrorResponse::class))],
        ),
        ApiResponse(responseCode = "411", description = "The request has no Content-Length", content = [Content()]),
        ApiResponse(responseCode = "413", description = "The file is larger than the artifact allows", content = [Content()]),
        ApiResponse(
            responseCode = "429",
            description = "The tenant uploaded too many artifacts recently",
            content = [Content(schema = Schema(implementation = ValidationErrorResponse::class))],
        ),
    )
    fun create(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @PathVariable id: UUID,
        @PathVariable name: String,
        @RequestPart("file") file: MultipartFile,
    ): ArtifactResponse {
        val permissions = principal.permissions()
        val service = service(ServiceId(id), permissions)
        val manager = manager(service)
        val option = declaredOption(service, name)

        if (file.isEmpty) {
            throw ResponseStatusException(HttpStatus.BAD_REQUEST, "the uploaded file is empty")
        }
        option.maxSizeBytes?.let { max ->
            if (file.size > max) {
                throw tooLarge(max)
            }
        }

        val type =
            ArtifactType.serviceScoped(name)
                ?: throw ResponseStatusException(HttpStatus.BAD_REQUEST, "unknown artifact '$name'")

        val filename = file.originalFilename ?: "artifact"

        val artifact =
            try {
                artifactService.store(
                    type,
                    service.id,
                    filename = filename,
                    contentType = file.contentType,
                    permissions = permissions,
                    inspect = { manager.inspectArtifact(type, filename, it) },
                    open = { file.inputStream },
                )
            } catch (e: IllegalArgumentException) {
                throw ResponseStatusException(HttpStatus.BAD_REQUEST, e.message, e)
            }

        activityLogService.log(
            artifact,
            ActivityLogSeverity.info,
            "${artifact.logText()} uploaded for service '${service.name.name}' " +
                "(generation ${artifact.generation}, ${artifact.sizeBytes} bytes)",
        )

        return artifact.toResponse(artifactService.isReferenced(artifact))
    }

    @Operation(operationId = "listServiceArtifacts")
    @GetMapping(value = ["/services/{id}/artifacts/{name}"])
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "A page of the artifact's generations"),
        ApiResponse(responseCode = "400", description = "Unknown artifact, or a page or page size out of range"),
        ApiResponse(responseCode = "404", description = "No such service"),
    )
    fun list(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @PathVariable id: UUID,
        @PathVariable name: String,
        @Parameter(
            description = "The 0-based page to read; the first page when left out.",
            schema = Schema(type = "integer", format = "int32", minimum = "0", defaultValue = "0"),
        )
        @RequestParam(required = false) page: Int? = null,
        @Parameter(
            description = "How many entries the page holds; at most 200, and 50 when left out.",
            schema = Schema(type = "integer", format = "int32", minimum = "1", maximum = "200", defaultValue = "50"),
        )
        @RequestParam(required = false) pageSize: Int? = null,
    ): PagedResponse<ArtifactResponse> {
        val permissions = principal.permissions()
        val service = service(ServiceId(id), permissions)
        declaredOption(service, name)

        val type =
            ArtifactType.serviceScoped(name)
                ?: throw ResponseStatusException(HttpStatus.BAD_REQUEST, "unknown artifact '$name'")

        val referenced = artifactService.referencedArtifacts(service.id)

        return artifactService
            .page(
                type = type,
                scope = service.id,
                permissions = permissions,
                page = Paging.page(page),
                pageSize = Paging.pageSize(pageSize),
            ).toPagedResponse { it.toResponse(referenced.contains(it.id)) }
    }

    @Operation(operationId = "downloadArtifact")
    @GetMapping(value = ["/artifacts/{id}"], produces = [MediaType.APPLICATION_OCTET_STREAM_VALUE])
    @ApiResponses(
        ApiResponse(
            responseCode = "200",
            description = "The stored file",
            content = [
                Content(
                    mediaType = MediaType.APPLICATION_OCTET_STREAM_VALUE,
                    schema = Schema(type = "string", format = "binary"),
                ),
            ],
        ),
        ApiResponse(responseCode = "206", description = "The requested slice of the file", content = [Content()]),
        ApiResponse(responseCode = "404", description = "No such artifact", content = [Content()]),
        ApiResponse(responseCode = "410", description = "The stored bytes are gone", content = [Content()]),
        ApiResponse(responseCode = "416", description = "The range starts past the file's end", content = [Content()]),
    )
    fun download(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @PathVariable id: UUID,
        @RequestHeader(HttpHeaders.RANGE, required = false) range: String?,
    ): ResponseEntity<Resource> {
        val artifact =
            artifactService.get(ArtifactId(id), principal.permissions())
                ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)

        return blobDownload(
            filename = artifact.filename,
            sizeBytes = artifact.sizeBytes,
            rangeHeader = range,
            open = { artifactService.open(artifact) },
            openRange = { offset, length -> artifactService.openRange(artifact, offset, length) },
        ) ?: throw ResponseStatusException(HttpStatus.GONE, "the stored file is no longer available")
    }

    @Operation(operationId = "deleteArtifact")
    @DeleteMapping(value = ["/artifacts/{id}"])
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @ApiResponses(
        ApiResponse(responseCode = "204", description = "Artifact deleted"),
        ApiResponse(
            responseCode = "409",
            description = "A configuration version still references it",
            content = [Content()],
        ),
        ApiResponse(
            responseCode = "400",
            description = "The artifact cannot be deleted",
            content = [Content(schema = Schema(implementation = ValidationErrorResponse::class))],
        ),
    )
    fun delete(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @PathVariable id: UUID,
    ) {
        val artifact =
            artifactService.get(ArtifactId(id), principal.permissions())
                ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)

        try {
            artifactService.delete(artifact)
        } catch (e: IllegalStateException) {
            throw ResponseStatusException(HttpStatus.CONFLICT, e.message, e)
        }

        activityLogService.log(
            artifact,
            ActivityLogSeverity.warning,
            "${artifact.logText()} deleted from service '${artifact.service.name.name}' " +
                "(generation ${artifact.generation})",
        )
    }

    private fun service(
        id: ServiceId,
        permissions: ResourcePermissions,
    ) = serviceService.get(id, permissions) ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)

    private fun declaredOption(
        service: ServiceEntity,
        name: String,
    ): ArtifactConfigurationOption =
        manager(service)
            .frontendConfiguration
            .editor
            .artifactOptions()
            .singleOrNull { it.artifactType == name }
            ?: throw ResponseStatusException(
                HttpStatus.BAD_REQUEST,
                "service type '${service.type}' has no artifact '$name'",
            )

    private fun manager(service: ServiceEntity): ServiceManager =
        serviceManagerRegistry.byType(service.type)
            ?: throw ResponseStatusException(HttpStatus.BAD_REQUEST, "unknown service type '${service.type}'")

    private fun tooLarge(max: Long) =
        ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "the file is larger than the $max bytes allowed")

    companion object {
        const val MULTIPART_OVERHEAD_BYTES = 64L * 1024
    }
}
