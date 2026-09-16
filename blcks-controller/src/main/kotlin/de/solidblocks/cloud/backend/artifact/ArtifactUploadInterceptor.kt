package de.solidblocks.cloud.backend.artifact

import de.solidblocks.cloud.backend.security.SolidblocksJwtPrincipal
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Lazy
import org.springframework.http.HttpMethod
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.web.servlet.HandlerInterceptor
import org.springframework.web.servlet.HandlerMapping
import org.springframework.web.servlet.config.annotation.InterceptorRegistry
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer
import java.util.UUID

/**
 * Refuses an artifact upload from its headers, before the multipart body is read (see
 * [ArtifactsController.checkUploadRequest]).
 *
 * This works only when `spring.servlet.multipart.resolve-lazily` is on. When it is off, the
 * `DispatcherServlet` parses and spools the full body before an interceptor runs.
 *
 * The interceptor ignores a caller that is not a [SolidblocksJwtPrincipal]. `PrincipalTypeInterceptor`
 * refuses that caller before the handler reads the body.
 */
class ArtifactUploadInterceptor(
    private val controller: ArtifactsController,
) : HandlerInterceptor {
    override fun preHandle(
        request: HttpServletRequest,
        response: HttpServletResponse,
        handler: Any,
    ): Boolean {
        if (request.method != HttpMethod.POST.name()) {
            return true
        }

        val principal =
            SecurityContextHolder.getContext().authentication?.principal as? SolidblocksJwtPrincipal ?: return true

        @Suppress("UNCHECKED_CAST")
        val variables =
            request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE) as? Map<String, String> ?: return true
        // an id that is not a UUID fails the handler's own binding
        val id = variables["id"]?.let { runCatching { UUID.fromString(it) }.getOrNull() } ?: return true
        val name = variables["name"] ?: return true

        controller.checkUploadRequest(principal, id, name, request.contentLengthLong)

        return true
    }

    companion object {
        /** The path of [ArtifactsController.create]. */
        const val UPLOAD_PATH = "/api/v1/services/*/artifacts/*"
    }
}

/** Registers the [ArtifactUploadInterceptor] for the upload path. */
@Configuration
class ArtifactUploadConfiguration(
    // lazy: the web layer reads this configuration before the controller bean exists
    @param:Lazy private val controller: ArtifactsController,
) : WebMvcConfigurer {
    override fun addInterceptors(registry: InterceptorRegistry) {
        registry.addInterceptor(ArtifactUploadInterceptor(controller)).addPathPatterns(ArtifactUploadInterceptor.UPLOAD_PATH)
    }
}
