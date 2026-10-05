package de.solidblocks.cloud.controller.testsupport

import de.solidblocks.cloud.backend.BackendServiceTestConfiguration
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.context.ActiveProfiles

const val TEST_PROFILE = "test"

@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.RUNTIME)
@SpringBootTest(classes = [BackendServiceTestConfiguration::class])
@ExtendWith(ModelTestbedExtension::class)
@ActiveProfiles(TEST_PROFILE)
annotation class BackendServiceTest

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
