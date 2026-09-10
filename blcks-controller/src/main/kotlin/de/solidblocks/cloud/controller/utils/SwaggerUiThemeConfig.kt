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

/**
 * The blcks theme for the swagger ui, and the one place that adds it to a page.
 *
 * The stylesheet is put in front of `</head>`, and so after the stylesheet of the swagger-ui
 * webjar: a rule of the theme with the same specificity as the swagger-ui rule it overrides
 * therefore wins. It is added as a `<style>` element and not as a `<link>`, because a second file
 * would need a path of its own below `/swagger-ui/`, which springdoc's resource resolver holds,
 * and a rule of its own in `SecurityConfig`.
 */
internal object SwaggerUiTheme {
    /** Classpath location of the stylesheet. */
    private const val STYLESHEET_LOCATION = "swagger-ui/blcks-theme.css"

    /** The closing tag the stylesheet is put in front of. */
    private const val HEAD_END = "</head>"

    /**
     * Read once when the class is loaded. A missing stylesheet is a broken build, not a page to
     * serve unstyled, so this fails while the context starts and not on the first request.
     */
    private val stylesheet: String =
        ClassPathResource(STYLESHEET_LOCATION).inputStream.use {
            it.readBytes().decodeToString()
        }

    /**
     * Answers [html] with the theme in its head, or unchanged when it has no head - a page whose
     * shape the webjar changed is still served, only unstyled.
     */
    fun addTo(html: String): String =
        if (HEAD_END in html) {
            html.replaceFirst(HEAD_END, "<style>\n$stylesheet</style>\n$HEAD_END")
        } else {
            html
        }
}

/**
 * Renders the swagger ui at `/swagger-ui.html` in the blcks colors.
 *
 * springdoc has no property for a custom stylesheet, and swagger-ui itself has no custom
 * properties to redefine - its colors are literals in the stylesheet of the webjar. The one
 * supported way in is the [SwaggerIndexTransformer] bean: `SwaggerWebMvcConfigurer` registers it
 * as a resource transformer over *every* asset below `/swagger-ui/`, not only over
 * `swagger-initializer.js`, so a transformer can add the theme to the index page as it is served.
 * springdoc declares its own bean `@ConditionalOnMissingBean`, so the bean here replaces it.
 */
@Configuration
class SwaggerUiThemeConfig {
    /**
     * Replaces springdoc's `indexPageTransformer`. `@Lazy(false)` matches the bean it replaces:
     * `SwaggerWebMvcConfigurer` is eager and needs it while the resource handlers are registered,
     * which the `openapi` profile would otherwise defer with its lazy initialization.
     */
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

/**
 * Adds [SwaggerUiTheme] to the swagger ui index page and leaves every other asset to the
 * transformer of springdoc, which writes the swagger ui configuration into
 * `swagger-initializer.js`.
 */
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
