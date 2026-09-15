package de.solidblocks.cloud.controller.utils

import de.solidblocks.cloud.backend.deployment.model.DeploymentLogPageResponse
import de.solidblocks.cloud.backend.model.PagedResponse
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.shouldBe
import io.swagger.v3.oas.annotations.responses.ApiResponses
import org.junit.jupiter.api.Test
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider
import org.springframework.core.annotation.AnnotatedElementUtils
import org.springframework.core.type.filter.AnnotationTypeFilter
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import java.lang.reflect.Method
import kotlin.reflect.jvm.kotlinFunction

/**
 * The response conventions every controller follows, checked over all of them so a new endpoint
 * cannot drift away from them again (issue #148).
 */
class ControllerConventionsTest {
    /**
     * A post that creates an entity and answers with its representation answers 201. A post that
     * is an action or is safe to repeat keeps its own status, so only the creating ones are named
     * here: `create…` by the naming convention, and the two registrations.
     */
    @Test
    fun `a create endpoint answers 201`() {
        val creates =
            endpoints()
                .filter { it.isAnnotationPresent(PostMapping::class.java) }
                .filter { it.name.startsWith("create") || it.name == "register" }

        creates.shouldNotBeEmpty()
        creates
            .filter { it.getAnnotation(ResponseStatus::class.java)?.value != HttpStatus.CREATED }
            .map { "${it.declaringClass.simpleName}.${it.name}" } shouldBe emptyList()
    }

    /**
     * And it says so in the spec. The status alone is what the endpoint answers; `@ApiResponses` is
     * what a reader of the published spec, and every generated client, is told it answers. An
     * endpoint that declares none is generated with the any-media type alone, so a client reads a
     * refusal as bytes it can get no message out of.
     */
    @Test
    fun `a create declares its 201`() {
        val creates =
            endpoints()
                .filter { it.isAnnotationPresent(PostMapping::class.java) }
                .filter { it.getAnnotation(ResponseStatus::class.java)?.value == HttpStatus.CREATED }

        creates.shouldNotBeEmpty()
        creates
            .filterNot { endpoint ->
                endpoint.getAnnotation(ApiResponses::class.java)?.value.orEmpty().any { it.responseCode == "201" }
            }.map { "${it.declaringClass.simpleName}.${it.name}" } shouldBe emptyList()
    }

    /**
     * A paginated endpoint takes the two parameters that page it. The envelope alone is not the
     * convention: an answer a caller cannot ask for a second page of is a list with extra fields.
     *
     * [DeploymentLogPageResponse] answers the same four fields under the same names and is checked
     * with the rest; it is a separate type only because it carries its window as well.
     */
    @Test
    fun `a paginated endpoint takes page and pageSize`() {
        val paged =
            endpoints().filter {
                it.returnType == PagedResponse::class.java || it.returnType == DeploymentLogPageResponse::class.java
            }

        paged.shouldNotBeEmpty()
        paged
            .filterNot { pagingParameters(it).containsAll(setOf("page", "pageSize")) }
            .map { "${it.declaringClass.simpleName}.${it.name}" } shouldBe emptyList()
    }

    /**
     * The other way round: an endpoint that takes `page` and `pageSize` answers a page. A list that
     * takes them and answers an array has no total, so a reader cannot tell that more is waiting.
     */
    @Test
    fun `an endpoint that takes page and pageSize answers a page`() {
        val takesPaging = endpoints().filter { pagingParameters(it).containsAll(setOf("page", "pageSize")) }

        takesPaging.shouldNotBeEmpty()
        takesPaging
            .filterNot {
                it.returnType == PagedResponse::class.java || it.returnType == DeploymentLogPageResponse::class.java
            }.map { "${it.declaringClass.simpleName}.${it.name}" } shouldBe emptyList()
    }

    /** The names of the method's `@RequestParam` parameters, read through Kotlin so they are not erased. */
    private fun pagingParameters(method: Method): Set<String> =
        method.kotlinFunction
            ?.parameters
            .orEmpty()
            .filter { parameter -> parameter.annotations.any { it is RequestParam } }
            .mapNotNull { it.name }
            .toSet()

    /**
     * `de.solidblocks.cloud` only: the s3 endpoints speak the S3 protocol, which says what they answer.
     *
     * Only request handlers, which is what a convention is about: a private helper can answer the
     * same type without being an endpoint. `@GetMapping` and its siblings are meta-annotated with
     * `@RequestMapping`, so one check covers them all.
     *
     * Synthetic methods are left out. A handler whose parameters have Kotlin defaults also compiles
     * to a `…$default` bridge that carries the same return type without the annotations, and only
     * the declared handler is an endpoint.
     */
    private fun endpoints(): List<Method> {
        val scanner = ClassPathScanningCandidateComponentProvider(false)
        scanner.addIncludeFilter(AnnotationTypeFilter(RestController::class.java))
        return scanner
            .findCandidateComponents("de.solidblocks.cloud")
            .mapNotNull { it.beanClassName }
            .flatMap { Class.forName(it).declaredMethods.toList() }
            .filterNot { it.isSynthetic }
            .filter { AnnotatedElementUtils.hasAnnotation(it, RequestMapping::class.java) }
    }
}
