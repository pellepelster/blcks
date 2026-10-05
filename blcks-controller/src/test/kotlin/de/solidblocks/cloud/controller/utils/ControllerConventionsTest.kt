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
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import java.lang.reflect.Method
import kotlin.reflect.jvm.kotlinFunction

class ControllerConventionsTest {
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

    @Test
    fun `a create declares its 201`() {
        val creates =
            endpoints()
                .filter { it.isAnnotationPresent(PostMapping::class.java) }
                .filter { it.getAnnotation(ResponseStatus::class.java)?.value == HttpStatus.CREATED }

        creates.shouldNotBeEmpty()
        creates
            .filterNot { endpoint ->
                endpoint
                    .getAnnotation(ApiResponses::class.java)
                    ?.value
                    .orEmpty()
                    .any { it.responseCode == "201" }
            }.map { "${it.declaringClass.simpleName}.${it.name}" } shouldBe emptyList()
    }

    @Test
    fun `an endpoint that answers 201 is a create`() {
        val answers201 =
            endpoints()
                .filter { it.isAnnotationPresent(PostMapping::class.java) }
                .filter { it.getAnnotation(ResponseStatus::class.java)?.value == HttpStatus.CREATED }

        answers201.shouldNotBeEmpty()
        answers201
            .filterNot { it.name.startsWith("create") || it.name == "register" }
            .map { "${it.declaringClass.simpleName}.${it.name}" } shouldBe emptyList()
    }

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

    @Test
    fun `an endpoint that takes page and pageSize answers a page`() {
        val takesPaging = endpoints().filter { pagingParameters(it).containsAll(setOf("page", "pageSize")) }

        takesPaging.shouldNotBeEmpty()
        takesPaging
            .filterNot {
                it.returnType == PagedResponse::class.java || it.returnType == DeploymentLogPageResponse::class.java
            }.map { "${it.declaringClass.simpleName}.${it.name}" } shouldBe emptyList()
    }

    private fun pagingParameters(method: Method): Set<String> =
        method.kotlinFunction
            ?.parameters
            .orEmpty()
            .filter { parameter -> parameter.annotations.any { it is RequestParam } }
            .mapNotNull { it.name }
            .toSet()

    @Test
    fun `a delete answers by what it does`() {
        val deletes =
            endpoints().filter { it.isAnnotationPresent(DeleteMapping::class.java) }

        deletes.shouldNotBeEmpty()

        deletes
            .filter { it.name == "delete" }
            .filter {
                it.getAnnotation(ResponseStatus::class.java)?.value != HttpStatus.NO_CONTENT ||
                    it.returnType != Void.TYPE
            }.map { "${it.declaringClass.simpleName}.${it.name}" } shouldBe emptyList()

        deletes
            .filter { it.name == "requestDeletion" }
            .filter { it.getAnnotation(ResponseStatus::class.java) != null || it.returnType == Void.TYPE }
            .map { "${it.declaringClass.simpleName}.${it.name}" } shouldBe emptyList()

        deletes
            .filterNot { it.name == "delete" || it.name == "requestDeletion" }
            .map { "${it.declaringClass.simpleName}.${it.name}" } shouldBe emptyList()
    }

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
