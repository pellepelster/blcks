package de.solidblocks.cloud.backend.security

import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.context.annotation.Configuration
import org.springframework.security.access.AccessDeniedException
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.web.method.HandlerMethod
import org.springframework.web.servlet.HandlerInterceptor
import org.springframework.web.servlet.config.annotation.InterceptorRegistry
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer

/**
 * Denies a request whose authenticated caller is not the kind of [SolidblocksPrincipal] the handler
 * asks for.
 *
 * Spring resolves an `@AuthenticationPrincipal` parameter to null when the principal on the context
 * is of another type. A handler that declares the parameter non-null then fails on the call itself,
 * and the caller gets a 500 for what is an authorization decision. This turns that mismatch into
 * the 403 it is, whichever filter authenticated the request.
 *
 * A nullable parameter is left alone: a handler that declares one (the whoami probe) says it serves
 * a caller it cannot identify, and answers for itself.
 *
 * The filters authenticate only their own paths, so no mismatch is reachable today; this keeps a
 * new filter, path or endpoint from reintroducing the 500.
 */
class PrincipalTypeInterceptor : HandlerInterceptor {
    override fun preHandle(
        request: HttpServletRequest,
        response: HttpServletResponse,
        handler: Any,
    ): Boolean {
        if (handler !is HandlerMethod) {
            return true
        }

        val principal = SecurityContextHolder.getContext().authentication?.principal ?: return true

        handler.methodParameters.forEach { parameter ->
            val type = parameter.parameterType
            if (parameter.getParameterAnnotation(AuthenticationPrincipal::class.java) == null ||
                !SolidblocksPrincipal::class.java.isAssignableFrom(type) ||
                parameter.isOptional
            ) {
                return@forEach
            }

            if (!type.isInstance(principal)) {
                // the type of the caller, never the caller itself
                throw AccessDeniedException("this endpoint is not open to a ${principal.javaClass.simpleName}")
            }
        }

        return true
    }
}

/** Registers the [PrincipalTypeInterceptor] for every request the dispatcher handles. */
@Configuration
class PrincipalTypeConfiguration : WebMvcConfigurer {
    override fun addInterceptors(registry: InterceptorRegistry) {
        registry.addInterceptor(PrincipalTypeInterceptor())
    }
}
