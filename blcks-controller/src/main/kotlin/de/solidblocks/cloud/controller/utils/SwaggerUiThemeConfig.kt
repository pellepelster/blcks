package de.solidblocks.cloud.controller.utils

import jakarta.servlet.http.HttpServletRequest
import org.springdoc.core.properties.SwaggerUiConfigProperties
import org.springdoc.core.properties.SwaggerUiOAuthProperties
import org.springdoc.core.providers.ObjectMapperProvider
import org.springdoc.webmvc.ui.SwaggerIndexPageTransformer
import org.springdoc.webmvc.ui.SwaggerIndexTransformer
import org.springdoc.webmvc.ui.SwaggerWelcomeCommon
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Lazy
import org.springframework.core.io.ClassPathResource
import org.springframework.core.io.Resource
import org.springframework.web.servlet.resource.ResourceTransformerChain
import org.springframework.web.servlet.resource.TransformedResource

internal object SwaggerUiTheme {
    private const val STYLESHEET_LOCATION = "swagger-ui/blcks-theme.css"

    private const val HEAD_END = "</head>"

    private val stylesheet: String =
        ClassPathResource(STYLESHEET_LOCATION).inputStream.use {
            it.readBytes().decodeToString()
        }

    fun addTo(html: String): String =
        if (HEAD_END in html) {
            html.replaceFirst(HEAD_END, "<style>\n$stylesheet</style>\n$HEAD_END")
        } else {
            html
        }
}

@Configuration
class SwaggerUiThemeConfig {
    @Bean
    @Lazy(false)
    fun indexPageTransformer(
        swaggerUiConfig: SwaggerUiConfigProperties,
        swaggerUiOAuthProperties: SwaggerUiOAuthProperties,
        swaggerWelcomeCommon: SwaggerWelcomeCommon,
        objectMapperProvider: ObjectMapperProvider,
    ): SwaggerIndexTransformer =
        BlcksSwaggerIndexTransformer(
            swaggerUiConfig,
            swaggerUiOAuthProperties,
            swaggerWelcomeCommon,
            objectMapperProvider,
        )
}

internal class BlcksSwaggerIndexTransformer(
    swaggerUiConfig: SwaggerUiConfigProperties,
    swaggerUiOAuthProperties: SwaggerUiOAuthProperties,
    swaggerWelcomeCommon: SwaggerWelcomeCommon,
    objectMapperProvider: ObjectMapperProvider,
) : SwaggerIndexPageTransformer(
        swaggerUiConfig,
        swaggerUiOAuthProperties,
        swaggerWelcomeCommon,
        objectMapperProvider,
    ) {
    override fun transform(
        request: HttpServletRequest,
        resource: Resource,
        transformerChain: ResourceTransformerChain,
    ): Resource {
        val transformed = super.transform(request, resource, transformerChain)
        if (!resource.url.path.endsWith("/index.html")) {
            return transformed
        }

        val themed = SwaggerUiTheme.addTo(transformed.inputStream.use { it.readBytes().decodeToString() })
        return TransformedResource(resource, themed.toByteArray())
    }
}
