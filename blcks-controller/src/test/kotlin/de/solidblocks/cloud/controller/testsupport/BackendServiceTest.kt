package de.solidblocks.cloud.controller.testsupport

import de.solidblocks.cloud.backend.BackendServiceTestConfiguration
import de.solidblocks.cloud.controller.jobs.JobCleanupExtension
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.context.ActiveProfiles

/**
 * Selects `application-test.yml`, which overlays the application's own `application.yml` rather
 * than replacing it - a test therefore runs against the real configuration with only the local
 * database and a few test-only values swapped in.
 *
 * That file lives in `src/test/resources` and must stay the only one: spring loads the first
 * `application-test.yml` on the classpath, so a second copy under `src/main/resources` is not
 * merged but silently ignored, and whatever it configures never reaches a test.
 */
const val TEST_PROFILE = "test"

/**
 * The context nearly every service and controller test wants: the backend beans against the local
 * test database, with each test starting from empty tables.
 *
 * Combine with `@DisableJobs` when the test only inspects what was scheduled rather than letting it
 * run, which is what most of them do. A test that needs the scheduler running wants
 * [BackendServiceTestWithJobs] instead, so its jobs are cleaned up between tests.
 */
@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.RUNTIME)
@SpringBootTest(classes = [BackendServiceTestConfiguration::class])
@ExtendWith(ModelTestbedExtension::class)
@ActiveProfiles(TEST_PROFILE)
annotation class BackendServiceTest

/** [BackendServiceTest] plus the cleanup that keeps one test's jobs out of the next one's scheduler. */
@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.RUNTIME)
@SpringBootTest(classes = [BackendServiceTestConfiguration::class])
@ExtendWith(JobCleanupExtension::class, ModelTestbedExtension::class)
@ActiveProfiles(TEST_PROFILE)
annotation class BackendServiceTestWithJobs

/**
 * The two secret keys the key-rotation paths are written against: 1 is the key at rest, 2 the one
 * rotated to.
 */
@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.RUNTIME)
@SpringBootTest(
    classes = [BackendServiceTestConfiguration::class],
    properties = [
        "solidblocks.secret-keys.1=insecure-default-secret-key",
        "solidblocks.secret-keys.2=the-rotated-key",
    ],
)
@ExtendWith(ModelTestbedExtension::class)
@ActiveProfiles(TEST_PROFILE)
annotation class BackendServiceTestWithRotatedKeys
