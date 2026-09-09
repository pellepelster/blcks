package de.solidblocks.cloud.controller.utils

import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider
import org.springframework.core.type.filter.AnnotationTypeFilter
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import java.lang.reflect.Method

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

    /** `de.solidblocks.cloud` only: the s3 endpoints speak the S3 protocol, which says what they answer. */
    private fun endpoints(): List<Method> {
        val scanner = ClassPathScanningCandidateComponentProvider(false)
        scanner.addIncludeFilter(AnnotationTypeFilter(RestController::class.java))
        return scanner
            .findCandidateComponents("de.solidblocks.cloud")
            .mapNotNull { it.beanClassName }
            .flatMap { Class.forName(it).declaredMethods.toList() }
    }
}
