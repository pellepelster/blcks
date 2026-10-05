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
                throw AccessDeniedException("this endpoint is not open to a ${principal.javaClass.simpleName}")
            }
        }

        return true
    }
}

@Configuration
class PrincipalTypeConfiguration : WebMvcConfigurer {
    override fun addInterceptors(registry: InterceptorRegistry) {
        registry.addInterceptor(PrincipalTypeInterceptor())
    }
}
