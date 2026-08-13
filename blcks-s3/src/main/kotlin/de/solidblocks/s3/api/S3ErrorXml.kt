package de.solidblocks.s3.api

import jakarta.servlet.http.HttpServletResponse
import java.util.UUID

/**
 * Renders S3 style XML error bodies (`<Error><Code>…</Code>…</Error>`).
 */
object S3ErrorXml {
    fun body(
        code: String,
        message: String,
        resource: String? = null,
    ): String =
        buildString {
            append("""<?xml version="1.0" encoding="UTF-8"?>""").append('\n')
            append("<Error>")
            append("<Code>").append(escape(code)).append("</Code>")
            append("<Message>").append(escape(message)).append("</Message>")
            if (resource != null) {
                append("<Resource>").append(escape(resource)).append("</Resource>")
            }
            append("<RequestId>").append(UUID.randomUUID().toString()).append("</RequestId>")
            append("</Error>")
        }

    fun write(
        response: HttpServletResponse,
        status: Int,
        code: String,
        message: String,
        resource: String? = null,
    ) {
        response.status = status
        response.contentType = "application/xml"
        response.characterEncoding = "UTF-8"
        response.writer.write(body(code, message, resource))
    }

    private fun escape(value: String) =
        value
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
}
