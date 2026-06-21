package de.solidblocks.cloud.ansible

import de.solidblocks.infra.test.SolidblocksTest
import de.solidblocks.infra.test.SolidblocksTestContext
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@ExtendWith(SolidblocksTest::class)
public class BackupAndRestoreTest {
    @Test
    fun testS3Bucket(context: SolidblocksTestContext) {
        val aws = context.aws()
        val bucket = aws.createBucket()

        bucket shouldBe "test-${context.testId.lowercase()}"
    }
}
