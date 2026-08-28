package de.solidblocks.cloud.backend.deployment

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class LogLevelTest {
    @Test
    fun `a level is read whatever case it was written in`() {
        LogLevel.ofWord("WARN") shouldBe LogLevel.warn
        LogLevel.ofWord("Error") shouldBe LogLevel.error
        LogLevel.ofWord(" info ") shouldBe LogLevel.info
    }

    // every library spells the same six its own way; a reader colouring a column knows none of them
    @Test
    fun `the spellings the logging libraries use fold onto the six`() {
        LogLevel.ofWord("warning") shouldBe LogLevel.warn
        LogLevel.ofWord("err") shouldBe LogLevel.error
        LogLevel.ofWord("severe") shouldBe LogLevel.error
        LogLevel.ofWord("critical") shouldBe LogLevel.fatal
        LogLevel.ofWord("emerg") shouldBe LogLevel.fatal
        LogLevel.ofWord("panic") shouldBe LogLevel.fatal
        LogLevel.ofWord("notice") shouldBe LogLevel.info
        LogLevel.ofWord("fine") shouldBe LogLevel.debug
        LogLevel.ofWord("finest") shouldBe LogLevel.trace
        LogLevel.ofWord("verbose") shouldBe LogLevel.trace
    }

    // postgres writes its severity as a word of its own: LOG is what most of its records
    // carry, and its debug levels are numbered
    @Test
    fun `the severities postgres writes fold onto the six`() {
        LogLevel.ofWord("LOG") shouldBe LogLevel.info
        LogLevel.ofWord("NOTICE") shouldBe LogLevel.info
        LogLevel.ofWord("WARNING") shouldBe LogLevel.warn
        LogLevel.ofWord("ERROR") shouldBe LogLevel.error
        LogLevel.ofWord("FATAL") shouldBe LogLevel.fatal
        LogLevel.ofWord("PANIC") shouldBe LogLevel.fatal
        LogLevel.ofWord("DEBUG1") shouldBe LogLevel.debug
        LogLevel.ofWord("DEBUG5") shouldBe LogLevel.debug
    }

    @Test
    fun `a word that names no level is none`() {
        LogLevel.ofWord("chatty") shouldBe null
        LogLevel.ofWord("") shouldBe null
        LogLevel.ofWord("4") shouldBe null
    }

    @Test
    fun `the syslog priorities map onto the levels a reader knows`() {
        LogLevel.ofPriority(0) shouldBe LogLevel.fatal
        LogLevel.ofPriority(1) shouldBe LogLevel.fatal
        LogLevel.ofPriority(2) shouldBe LogLevel.fatal
        LogLevel.ofPriority(3) shouldBe LogLevel.error
        LogLevel.ofPriority(4) shouldBe LogLevel.warn
        LogLevel.ofPriority(5) shouldBe LogLevel.info
        LogLevel.ofPriority(6) shouldBe LogLevel.info
        LogLevel.ofPriority(7) shouldBe LogLevel.debug
    }

    @Test
    fun `a number outside the syslog range is no priority at all`() {
        LogLevel.ofPriority(-1) shouldBe null
        LogLevel.ofPriority(8) shouldBe null
    }
}
