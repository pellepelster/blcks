package de.solidblocks.cloud.backend.configuration

import org.springframework.context.annotation.Configuration
import org.springframework.core.io.Resource
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry
import org.springframework.web.servlet.config.annotation.ViewControllerRegistry
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer
import org.springframework.web.servlet.resource.PathResourceResolver

/**
 * Serves the console (the Angular frontend the controller build bakes into the
 * jar under `static/console`) at `/console`. Browsers reach it through caddy at
 * `console.<root domain>`, which prefixes the path on the way in - the app is
 * built against the host root, so its asset urls only resolve through caddy.
 * Paths without a matching file fall back to `index.html` so the Angular router
 * owns them; a jar built without the console (e.g. plain local development)
 * simply answers 404.
 */
@Configuration
class ConsoleConfiguration : WebMvcConfigurer {
    // the console's entry points ("/console" and the "/console/" caddy produces
    // for the host root) carry no file name, so they are forwarded to the index
    // instead of relying on the resource handler's pattern matching them
    override fun addViewControllers(registry: ViewControllerRegistry) {
        registry.addViewController("/console").setViewName("forward:/console/index.html")
        registry.addViewController("/console/").setViewName("forward:/console/index.html")
    }

    override fun addResourceHandlers(registry: ResourceHandlerRegistry) {
        registry
            .addResourceHandler("/console/**")
            .addResourceLocations("classpath:/static/console/")
            .resourceChain(true)
            .addResolver(
                object : PathResourceResolver() {
                    override fun getResource(
                        resourcePath: String,
                        location: Resource,
                    ): Resource? {
                        val requested = location.createRelative(resourcePath)
                        return if (requested.isReadable) {
                            requested
                        } else {
                            location.createRelative("index.html").takeIf { it.isReadable }
                        }
                    }
                },
            )
    }
}
