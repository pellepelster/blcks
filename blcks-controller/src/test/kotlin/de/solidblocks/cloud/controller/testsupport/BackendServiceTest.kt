package de.solidblocks.cloud.controller.testsupport

import de.solidblocks.cloud.backend.BackendServiceTestConfiguration
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.context.ActiveProfiles

/**
 * Selects `application-test.yml`, which overlays `application.yml` rather than replacing it, so a
 * test runs against the real configuration with the local database and a few test values swapped
 * in.
 *
 * That file lives in `src/test/resources` and has to stay the only one: spring loads the first
 * `application-test.yml` on the classpath and ignores a second copy without a word.
 */
const val TEST_PROFILE = "test"

/**
 * The context nearly every service and controller test wants: the backend beans against the local
 * test database, each test starting from empty tables.
 *
 * The scheduler runs unless the test says otherwise, and its jobs are stopped before every wipe, so
 * no test keeps another's jobs (see the `BeforeSchemaCleanup` bean of
 * [BackendServiceTestConfiguration]). Combine with `@DisableJobs` when the test only inspects what
 * was scheduled.
 */
@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.RUNTIME)
@SpringBootTest(classes = [BackendServiceTestConfiguration::class])
@ExtendWith(ModelTestbedExtension::class)
@ActiveProfiles(TEST_PROFILE)
annotation class BackendServiceTest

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
