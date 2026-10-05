package de.solidblocks.cloud.backend.configuration

import org.springframework.context.annotation.Configuration
import org.springframework.core.io.Resource
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry
import org.springframework.web.servlet.config.annotation.ViewControllerRegistry
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer
import org.springframework.web.servlet.resource.PathResourceResolver

@Configuration
class ConsoleConfiguration : WebMvcConfigurer {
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
