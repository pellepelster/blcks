package de.solidblocks.s3

import de.solidblocks.s3.api.S3Controller
import de.solidblocks.s3.api.S3ErrorAdvice
import de.solidblocks.s3.api.S3ErrorXml
import de.solidblocks.s3.auth.SigV4AuthenticationFilter
import de.solidblocks.s3.auth.SigV4Verifier
import de.solidblocks.s3.storage.FilesystemStorageBackend
import de.solidblocks.s3.storage.S3BucketPathResolver
import de.solidblocks.s3.storage.S3StorageBackend
import org.springframework.beans.factory.ObjectProvider
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.annotation.Order
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.config.http.SessionCreationPolicy
import org.springframework.security.web.SecurityFilterChain
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter
import java.nio.file.Path

/**
 * Wires the S3 compatible API into an embedding Spring application via `@Import`. The
 * application must provide an [S3AccessCallback] bean - credentials and bucket
 * authorization live there, not in configuration.
 */
@Configuration
@EnableConfigurationProperties(S3Properties::class)
class S3Configuration {
    // The resolver is optional (unlike S3AccessCallback): standalone use keeps the
    // flat <root>/<bucket> layout, an embedding application may nest buckets.
    @Bean
    fun s3StorageBackend(
        properties: S3Properties,
        resolver: ObjectProvider<S3BucketPathResolver>,
    ): S3StorageBackend =
        FilesystemStorageBackend(
            Path.of(properties.dataDir),
            resolver.getIfAvailable { S3BucketPathResolver.FLAT },
        )

    @Bean
    fun s3Controller(
        storage: S3StorageBackend,
        accessCallback: S3AccessCallback,
    ) = S3Controller(storage, accessCallback)

    @Bean
    fun s3ErrorAdvice() = S3ErrorAdvice()

    /**
     * Dedicated filter chain for the `/s3` path tree. Ordered ahead of the application's
     * default chain (which has no explicit order and therefore lowest precedence), so S3
     * requests never reach the application's own authentication. The SigV4 filter is
     * instantiated here instead of as a bean so Spring Boot does not also register it as
     * a servlet filter for every request.
     */
    @Bean
    @Order(50)
    fun s3SecurityFilterChain(
        http: HttpSecurity,
        properties: S3Properties,
        accessCallback: S3AccessCallback,
    ): SecurityFilterChain {
        val filter =
            SigV4AuthenticationFilter(
                SigV4Verifier(accessCallback, properties.maxClockSkew),
                proxiedPathPrefix = PATH_PREFIX,
            )

        return http
            .securityMatcher("$PATH_PREFIX/**")
            .csrf { it.disable() }
            // the default no-cache headers include `Expires: 0`, which is not a valid http
            // date - aws-sdk-go-v2 based clients (hugo deploy) fail deserializing responses
            // carrying it; objects advertise their real Cache-Control themselves
            .headers { headers -> headers.cacheControl { it.disable() } }
            .sessionManagement { it.sessionCreationPolicy(SessionCreationPolicy.STATELESS) }
            .addFilterBefore(filter, AnonymousAuthenticationFilter::class.java)
            .authorizeHttpRequests { it.anyRequest().authenticated() }
            .exceptionHandling {
                it.authenticationEntryPoint { request, response, _ ->
                    S3ErrorXml.write(response, 403, "AccessDenied", "access denied", request.requestURI)
                }
            }.build()
    }

    companion object {
        /** Path the S3 API is mounted under. */
        const val PATH_PREFIX = "/s3"
    }
}
