package de.solidblocks.cloud.ansible.events

import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import org.junit.jupiter.api.Test

class AnsibleEventParserTest {
    @Test
    fun `parses a play_start event`() {
        val event = AnsibleEventParser.parse("""{"event": "play_start", "play": "all"}""")
        event.shouldBeInstanceOf<AnsibleEvent.PlayStart>().play shouldBe "all"
    }

    @Test
    fun `parses a task_start event`() {
        val event = AnsibleEventParser.parse("""{"event": "task_start", "task": "Gathering Facts"}""")
        event.shouldBeInstanceOf<AnsibleEvent.TaskStart>().task shouldBe "Gathering Facts"
    }

    @Test
    fun `parses an ok event`() {
        val event = AnsibleEventParser.parse("""{"event": "ok", "host": "10.0.0.5", "task": "Update", "changed": true}""")
        event.shouldBeInstanceOf<AnsibleEvent.Ok>().let {
            it.host shouldBe "10.0.0.5"
            it.task shouldBe "Update"
            it.changed shouldBe true
        }
    }

    @Test
    fun `parses a failed event mapping ignore_errors and msg`() {
        val event =
            AnsibleEventParser.parse(
                """{"event": "failed", "host": "10.0.0.5", "task": "Boom", "ignore_errors": true, "msg": "kaboom"}""",
            )
        event.shouldBeInstanceOf<AnsibleEvent.Failed>().let {
            it.ignoreErrors shouldBe true
            it.msg shouldBe "kaboom"
        }
    }

    @Test
    fun `parses a skipped event`() {
        val event = AnsibleEventParser.parse("""{"event": "skipped", "host": "10.0.0.5", "task": "Skip"}""")
        event.shouldBeInstanceOf<AnsibleEvent.Skipped>().host shouldBe "10.0.0.5"
    }

    @Test
    fun `parses an unreachable event with a null msg`() {
        val event = AnsibleEventParser.parse("""{"event": "unreachable", "host": "10.0.0.5", "task": "Ping"}""")
        event.shouldBeInstanceOf<AnsibleEvent.Unreachable>().msg shouldBe null
    }

    @Test
    fun `parses a stats event with per-host summaries`() {
        val event =
            AnsibleEventParser.parse(
                """{"event": "stats", "hosts": {"10.0.0.5": {"ok": 12, "changed": 7, "failures": 0, "unreachable": 0}}}""",
            )
        val stats = event.shouldBeInstanceOf<AnsibleEvent.Stats>()
        stats.hosts.getValue("10.0.0.5").let {
            it.ok shouldBe 12
            it.changed shouldBe 7
            it.failures shouldBe 0
            it.unreachable shouldBe 0
        }
    }

    @Test
    fun `ignores unknown fields`() {
        val event = AnsibleEventParser.parse("""{"event": "task_start", "task": "x", "future_field": 42}""")
        event.shouldBeInstanceOf<AnsibleEvent.TaskStart>().task shouldBe "x"
    }
}
