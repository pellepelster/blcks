package de.solidblocks.s3

import de.solidblocks.s3.api.S3Controller
import de.solidblocks.s3.api.S3ErrorAdvice
import de.solidblocks.s3.api.S3ErrorXml
import de.solidblocks.s3.auth.SigV4AuthenticationFilter
import de.solidblocks.s3.auth.SigV4Verifier
import de.solidblocks.s3.storage.BinaryStorageS3Backend
import de.solidblocks.s3.storage.S3BucketPathResolver
import de.solidblocks.s3.storage.S3StorageBackend
import de.solidblocks.storage.BinaryStorage
import de.solidblocks.storage.FilesystemBinaryStorage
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

@Configuration
@EnableConfigurationProperties(S3Properties::class)
class S3Configuration {
    @Bean
    fun s3StorageBackend(
        properties: S3Properties,
        storage: ObjectProvider<BinaryStorage>,
        resolver: S3BucketPathResolver,
    ): S3StorageBackend =
        BinaryStorageS3Backend(
            storage.getIfAvailable { FilesystemBinaryStorage(Path.of(properties.dataDir)) },
            resolver,
        )

    @Bean
    fun s3Controller(
        storage: S3StorageBackend,
        accessCallback: S3AccessCallback,
    ) = S3Controller(storage, accessCallback)

    @Bean
    fun s3ErrorAdvice() = S3ErrorAdvice()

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
        const val PATH_PREFIX = "/s3"
    }
}
