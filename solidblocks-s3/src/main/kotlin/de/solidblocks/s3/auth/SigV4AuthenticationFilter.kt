package de.solidblocks.s3.auth

import de.solidblocks.s3.api.S3ErrorXml
import io.github.oshai.kotlinlogging.KotlinLogging
import jakarta.servlet.FilterChain
import jakarta.servlet.ReadListener
import jakarta.servlet.ServletInputStream
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletRequestWrapper
import jakarta.servlet.http.HttpServletResponse
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.web.filter.OncePerRequestFilter

/**
 * Authenticates S3 API requests via [SigV4Verifier]. Unlike the fall-through token
 * filters this one is the only authentication mechanism on its filter chain, so it
 * writes the S3 XML error itself and stops the chain on failure. For the `STREAMING-*`
 * payload modes the request is wrapped so downstream code reads the de-chunked body.
 */
class SigV4AuthenticationFilter(
    private val verifier: SigV4Verifier,
) : OncePerRequestFilter() {
    private val logger = KotlinLogging.logger {}

    override fun doFilterInternal(
        request: HttpServletRequest,
        response: HttpServletResponse,
        filterChain: FilterChain,
    ) {
        val sigV4Request =
            SigV4Request(
                method = request.method,
                rawUri = request.requestURI,
                rawQuery = request.queryString,
                headers =
                    request
                        .headerNames
                        .asSequence()
                        .associate { name -> name.lowercase() to request.getHeaders(name).toList() },
            )

        when (val result = verifier.verify(sigV4Request)) {
            is SigV4Result.Rejected -> {
                logger.warn {
                    "rejected ${request.method} ${request.requestURI}: ${result.code} (${result.message})"
                }
                S3ErrorXml.write(response, result.status, result.code, result.message, request.requestURI)
            }

            is SigV4Result.Authenticated -> {
                SecurityContextHolder.getContext().authentication = S3AuthenticationToken(result.accessKeyId)

                val payloadMode = request.getHeader("x-amz-content-sha256")
                val effectiveRequest =
                    if (payloadMode in SigV4Verifier.STREAMING_PAYLOAD_MODES) AwsChunkedRequestWrapper(request) else request

                filterChain.doFilter(effectiveRequest, response)
            }
        }
    }

    /**
     * Presents an `aws-chunked` request as its decoded payload: `getInputStream` de-chunks,
     * the content length is taken from `x-amz-decoded-content-length` and `aws-chunked` is
     * removed from `Content-Encoding`.
     */
    private class AwsChunkedRequestWrapper(
        request: HttpServletRequest,
    ) : HttpServletRequestWrapper(request) {
        private val decoded by lazy { AwsChunkedInputStream(super.getInputStream()) }

        override fun getInputStream(): ServletInputStream =
            object : ServletInputStream() {
                override fun read() = decoded.read()

                override fun read(
                    b: ByteArray,
                    off: Int,
                    len: Int,
                ) = decoded.read(b, off, len)

                override fun isFinished() = false

                override fun isReady() = true

                override fun setReadListener(readListener: ReadListener) = throw UnsupportedOperationException()
            }

        override fun getContentLengthLong() = getHeader("x-amz-decoded-content-length")?.toLongOrNull() ?: -1L

        override fun getContentLength() = getContentLengthLong().toInt()

        override fun getHeader(name: String): String? {
            if (name.equals("content-encoding", ignoreCase = true)) {
                return super
                    .getHeader(name)
                    ?.split(',')
                    ?.map { it.trim() }
                    ?.filter { !it.equals("aws-chunked", ignoreCase = true) }
                    ?.joinToString(", ")
                    ?.ifEmpty { null }
            }
            if (name.equals("content-length", ignoreCase = true)) {
                return getContentLengthLong().takeIf { it >= 0 }?.toString()
            }
            return super.getHeader(name)
        }
    }
}
