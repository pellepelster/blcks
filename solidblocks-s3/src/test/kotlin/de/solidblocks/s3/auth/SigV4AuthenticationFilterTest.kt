package de.solidblocks.s3.auth

import de.solidblocks.s3.S3AccessCallback
import de.solidblocks.s3.S3AccessResult
import de.solidblocks.s3.S3Operation
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.springframework.mock.web.MockFilterChain
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.security.core.context.SecurityContextHolder
import software.amazon.awssdk.http.ContentStreamProvider
import software.amazon.awssdk.http.SdkHttpMethod
import software.amazon.awssdk.http.SdkHttpRequest
import software.amazon.awssdk.http.auth.aws.signer.AwsV4FamilyHttpSigner
import software.amazon.awssdk.http.auth.aws.signer.AwsV4HttpSigner
import software.amazon.awssdk.identity.spi.AwsCredentialsIdentity
import java.time.Duration

/**
 * The filter must accept both ways the API is reached: directly under its mount path
 * (`/s3/<bucket>`, signed with the prefix) and through a proxy publishing it at the
 * root of a dedicated host (`s3.example.com/<bucket>`, signed without the prefix).
 */
class SigV4AuthenticationFilterTest {
    private val resolvedBuckets = mutableListOf<String?>()

    private val callback =
        object : S3AccessCallback {
            override fun resolveSecretKey(
                accessKeyId: String,
                bucket: String?,
            ): String? {
                resolvedBuckets.add(bucket)
                return if (accessKeyId == ACCESS_KEY) SECRET_KEY else null
            }

            override fun checkAccess(
                accessKeyId: String,
                bucket: String,
                operation: S3Operation,
                key: String?,
            ) = S3AccessResult.GRANTED
        }

    private val filter =
        SigV4AuthenticationFilter(SigV4Verifier(callback, Duration.ofMinutes(15)), proxiedPathPrefix = "/s3")

    @AfterEach
    fun clearContext() {
        SecurityContextHolder.clearContext()
    }

    /** Signs `host` + `path` the way an S3 client does, and returns the resulting headers. */
    private fun sign(
        host: String,
        path: String,
    ): Map<String, String> {
        val signed =
            AwsV4HttpSigner.create().sign {
                it
                    .identity(AwsCredentialsIdentity.create(ACCESS_KEY, SECRET_KEY))
                    .request(
                        SdkHttpRequest
                            .builder()
                            .method(SdkHttpMethod.GET)
                            .protocol("http")
                            .host(host)
                            .encodedPath(path)
                            .appendRawQueryParameter("list-type", "2")
                            .build(),
                    ).payload(ContentStreamProvider { ByteArray(0).inputStream() })
                    .putProperty(AwsV4HttpSigner.SERVICE_SIGNING_NAME, "s3")
                    .putProperty(AwsV4HttpSigner.REGION_NAME, "blcks")
                    .putProperty(AwsV4FamilyHttpSigner.PAYLOAD_SIGNING_ENABLED, false)
                    .putProperty(AwsV4HttpSigner.DOUBLE_URL_ENCODE, false)
                    .putProperty(AwsV4HttpSigner.NORMALIZE_PATH, false)
            }
        return signed.request().headers().mapValues { it.value.joinToString(",") }
    }

    private fun request(
        uri: String,
        headers: Map<String, String>,
        forwardedHost: String? = null,
    ): MockHttpServletRequest =
        MockHttpServletRequest("GET", uri).apply {
            queryString = "list-type=2"
            headers.forEach { (name, value) -> addHeader(name, value) }
            forwardedHost?.let { addHeader("X-Forwarded-Host", it) }
        }

    @Test
    fun `a request signed for the mount path is authenticated`() {
        val request = request("/s3/bucket1", sign("localhost:8080", "/s3/bucket1"))
        val chain = MockFilterChain()

        filter.doFilter(request, MockHttpServletResponse(), chain)

        chain.request shouldBe request
        (SecurityContextHolder.getContext().authentication as S3AuthenticationToken).accessKeyId shouldBe ACCESS_KEY
        resolvedBuckets shouldBe listOf("bucket1")
    }

    @Test
    fun `a proxied request signed for the root of the s3 host is authenticated`() {
        // the client signed s3.example.com/bucket1; caddy forwards it as /s3/bucket1
        val headers = sign("s3.example.com", "/bucket1")
        val request = request("/s3/bucket1", headers, forwardedHost = "s3.example.com")
        val chain = MockFilterChain()

        filter.doFilter(request, MockHttpServletResponse(), chain)

        chain.request shouldBe request
        (SecurityContextHolder.getContext().authentication as S3AuthenticationToken).accessKeyId shouldBe ACCESS_KEY
        resolvedBuckets shouldBe listOf("bucket1")
    }

    @Test
    fun `a request addressing no bucket resolves a null bucket`() {
        filter.doFilter(request("/s3/", sign("localhost:8080", "/s3/")), MockHttpServletResponse(), MockFilterChain())

        resolvedBuckets shouldBe listOf(null)
    }

    @Test
    fun `a proxied request whose signature does not match is rejected`() {
        val headers = sign("s3.example.com", "/other-bucket")
        val response = MockHttpServletResponse()

        filter.doFilter(request("/s3/bucket1", headers, forwardedHost = "s3.example.com"), response, MockFilterChain())

        response.status shouldBe 403
        response.contentAsString shouldContain "SignatureDoesNotMatch"
        SecurityContextHolder.getContext().authentication shouldBe null
    }

    companion object {
        private const val ACCESS_KEY = "test-access-key"
        private const val SECRET_KEY = "test-secret-key"
    }
}
