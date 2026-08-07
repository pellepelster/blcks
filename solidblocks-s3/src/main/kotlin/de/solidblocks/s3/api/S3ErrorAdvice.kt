package de.solidblocks.s3.api

import de.solidblocks.s3.storage.InvalidKeyException
import de.solidblocks.s3.storage.InvalidPartException
import de.solidblocks.s3.storage.NoSuchBucketException
import de.solidblocks.s3.storage.NoSuchUploadException
import io.github.oshai.kotlinlogging.KotlinLogging
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice

/**
 * Renders errors from the [S3Controller] as S3 XML `<Error>` documents. Scoped to the S3
 * controller so the application's JSON error handling stays untouched.
 */
@RestControllerAdvice(assignableTypes = [S3Controller::class])
class S3ErrorAdvice {
    private val logger = KotlinLogging.logger {}

    @ExceptionHandler(S3Exception::class)
    fun s3Exception(
        exception: S3Exception,
        request: HttpServletRequest,
    ) = error(exception.status, exception.code, exception.message, request)

    @ExceptionHandler(NoSuchBucketException::class)
    fun noSuchBucket(
        exception: NoSuchBucketException,
        request: HttpServletRequest,
    ) = error(404, "NoSuchBucket", exception.message ?: "no such bucket", request)

    @ExceptionHandler(NoSuchUploadException::class)
    fun noSuchUpload(
        exception: NoSuchUploadException,
        request: HttpServletRequest,
    ) = error(404, "NoSuchUpload", exception.message ?: "no such upload", request)

    @ExceptionHandler(InvalidKeyException::class)
    fun invalidKey(
        exception: InvalidKeyException,
        request: HttpServletRequest,
    ) = error(400, "InvalidRequest", exception.message ?: "invalid key", request)

    @ExceptionHandler(InvalidPartException::class)
    fun invalidPart(
        exception: InvalidPartException,
        request: HttpServletRequest,
    ) = error(400, "InvalidPart", exception.message ?: "invalid part", request)

    @ExceptionHandler(Exception::class)
    fun internalError(
        exception: Exception,
        request: HttpServletRequest,
    ): ResponseEntity<String> {
        logger.error(exception) { "S3 request failed: ${request.method} ${request.requestURI}" }
        return error(500, "InternalError", "internal error", request)
    }

    private fun error(
        status: Int,
        code: String,
        message: String,
        request: HttpServletRequest,
    ): ResponseEntity<String> {
        logger.warn { "${request.method} ${request.requestURI} failed: $status $code ($message)" }
        return ResponseEntity
            .status(HttpStatus.valueOf(status))
            .contentType(MediaType.APPLICATION_XML)
            .body(S3ErrorXml.body(code, message, request.requestURI))
    }
}
