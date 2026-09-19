package de.solidblocks.cloud.controller.service.model

import de.solidblocks.base.ErrorCodes
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Test

class ConfigurationOptionValidationTest {
    private val version =
        ChoiceConfigurationOption.dropdown(
            "version",
            listOf(DropdownChoice("PostgreSQL 16", "16"), DropdownChoice("PostgreSQL 15", "15")),
            required = true,
        )

    private val libraries =
        ChoiceConfigurationOption.tag(
            "libraries",
            listOf(DropdownChoice("pgaudit", "pgaudit"), DropdownChoice("pg_stat_statements", "pg_stat_statements")),
        )

    /** The reader knows an option by its title; the field stays the attribute, for the console. */
    @Test
    fun `a message names the option by its title, and the error stays on its attribute`() {
        val retention =
            NumberConfigurationOption(
                "backupRetentionDays",
                required = true,
                title = "Recovery window (days)",
                validators = listOf(RangeValidator(min = 1)),
            )

        val tooShort = retention.validate("0").single()
        tooShort.message shouldBe "'Recovery window (days)' must be at least 1"
        tooShort.field shouldBe "backupRetentionDays"

        retention.validate(null).single().message shouldBe "'Recovery window (days)' is required"
    }

    @Test
    fun `a valid dropdown choice passes`() {
        version.validate("16").shouldBeEmpty()
    }

    @Test
    fun `an unknown dropdown choice is rejected`() {
        val errors = version.validate("99")
        errors shouldHaveSize 1
        errors.first().code shouldBe ErrorCodes.INVALID_CHOICE
        errors.first().field shouldBe "version"
    }

    private val networkAccess =
        ChoiceConfigurationOption.card(
            "networkAccess",
            listOf(DropdownChoice("Mutual TLS", "mtls"), DropdownChoice("WireGuard", "wireguard")),
            required = true,
        )

    @Test
    fun `a valid card choice passes`() {
        networkAccess.validate("mtls").shouldBeEmpty()
    }

    @Test
    fun `an unknown card choice is rejected`() {
        val errors = networkAccess.validate("vpn")
        errors shouldHaveSize 1
        errors.first().code shouldBe ErrorCodes.INVALID_CHOICE
        errors.first().field shouldBe "networkAccess"
    }

    @Test
    fun `a missing required value is rejected`() {
        version.validate(null).first().code shouldBe ErrorCodes.REQUIRED
        version.validate("").first().code shouldBe ErrorCodes.REQUIRED
    }

    @Test
    fun `a multi-select flags only the unknown names`() {
        val errors = libraries.validate(listOf("pgaudit", "bogus"))
        errors shouldHaveSize 1
        errors.first().code shouldBe ErrorCodes.INVALID_CHOICE
    }

    @Test
    fun `a non-required text option accepts an empty value`() {
        TextConfigurationOption("image").validate("").shouldBeEmpty()
    }

    @Test
    fun `a required text option rejects a blank value`() {
        TextConfigurationOption("image", required = true).validate("   ").first().code shouldBe ErrorCodes.REQUIRED
    }

    private val name =
        TextConfigurationOption(
            "name",
            validators = listOf(LengthValidator(min = 3), RegexValidator("[a-z]+", "letters only")),
        )

    @Test
    fun `declared validators run on a non-empty value`() {
        name.validate("db").first().code shouldBe ErrorCodes.MIN_LENGTH
        name.validate("DB-name").first().code shouldBe ErrorCodes.PATTERN
        name.validate("database").shouldBeEmpty()
    }

    @Test
    fun `validators are skipped for an empty non-required value`() {
        name.validate("").shouldBeEmpty()
    }

    private val tls = BooleanConfigurationOption("tls")

    @Test
    fun `a boolean option accepts true and false`() {
        tls.validate(true).shouldBeEmpty()
        tls.validate(false).shouldBeEmpty()
    }

    @Test
    fun `a boolean option rejects a non-boolean value`() {
        val errors = tls.validate("yes")
        errors shouldHaveSize 1
        errors.first().code shouldBe ErrorCodes.INVALID_BOOLEAN
        errors.first().field shouldBe "tls"
    }

    @Test
    fun `a required boolean option rejects a missing value`() {
        BooleanConfigurationOption("tls", required = true).validate(null).first().code shouldBe ErrorCodes.REQUIRED
    }

    private val environment = KeyValueConfigurationOption("environment")

    @Test
    fun `a key value option accepts an object of strings, empty included`() {
        environment.validate(mapOf("SPRING_PROFILES_ACTIVE" to "prod", "EMPTY" to "")).shouldBeEmpty()
        environment.validate(emptyMap<String, String>()).shouldBeEmpty()
    }

    @Test
    fun `a key value option rejects anything but an object of strings`() {
        environment.validate("A=b").map { it.code to it.field } shouldBe listOf(ErrorCodes.INVALID_VALUE to "environment")
        environment.validate(listOf("A")).map { it.code to it.field } shouldBe listOf(ErrorCodes.INVALID_VALUE to "environment")

        val nested = environment.validate(mapOf("A" to mapOf("b" to "c"), "B" to 1, "" to "x"))
        nested.map { it.code to it.field } shouldBe List(3) { ErrorCodes.INVALID_VALUE to "environment" }
        nested[0].message shouldContain "'A'"
        nested[2].message shouldContain "without a key"
    }

    private val settings =
        TypedKeyValueConfigurationOption(
            "settings",
            keys =
                listOf(
                    BooleanConfigurationOption("debug", title = "Debug output"),
                    TextConfigurationOption("prefix"),
                    ChoiceConfigurationOption.dropdown(
                        "logLevel",
                        listOf(DropdownChoice("Info", "info"), DropdownChoice("Debug", "debug")),
                    ),
                ),
        )

    @Test
    fun `a typed key value option accepts values of the declared types`() {
        settings.validate(mapOf("debug" to true, "prefix" to "app", "logLevel" to "info")).shouldBeEmpty()
    }

    @Test
    fun `a typed key value option rejects an unknown key`() {
        val errors = settings.validate(mapOf("bogus" to "x"))
        errors shouldHaveSize 1
        errors.first().code shouldBe ErrorCodes.UNKNOWN_KEY
        errors.first().field shouldBe "settings"
    }

    @Test
    fun `a typed key value option delegates value validation to the key's option`() {
        val choiceErrors = settings.validate(mapOf("logLevel" to "trace"))
        choiceErrors shouldHaveSize 1
        choiceErrors.first().code shouldBe ErrorCodes.INVALID_CHOICE
        choiceErrors.first().field shouldBe "logLevel"

        val booleanErrors = settings.validate(mapOf("debug" to "yes"))
        booleanErrors shouldHaveSize 1
        booleanErrors.first().code shouldBe ErrorCodes.INVALID_BOOLEAN
        booleanErrors.first().field shouldBe "debug"
    }

    @Test
    fun `a typed key value option rejects a non-object value`() {
        settings.validate("debug=true").first().code shouldBe ErrorCodes.INVALID_VALUE
    }

    @Test
    fun `a non-required typed key value option accepts an empty map`() {
        settings.validate(emptyMap<String, Any?>()).shouldBeEmpty()
    }

    private val ports =
        ListConfigurationOption(
            "ports",
            options =
                listOf(
                    NumberConfigurationOption(
                        "port",
                        required = true,
                        validators = listOf(RequiredValidator(), RangeValidator(min = 1, max = 65535)),
                    ),
                    ChoiceConfigurationOption.dropdown(
                        "protocol",
                        listOf(DropdownChoice("TCP", "tcp"), DropdownChoice("UDP", "udp")),
                        required = true,
                    ),
                ),
        )

    @Test
    fun `a list option accepts items built from its own options`() {
        ports
            .validate(listOf(mapOf("port" to "8080", "protocol" to "tcp"), mapOf("port" to "9090", "protocol" to "udp")))
            .shouldBeEmpty()
    }

    /**
     * The field names the item it came from: a sub-option's own attribute is unique only inside
     * the item, and the console binds an error to whichever field carries its name.
     */
    @Test
    fun `a list option validates each item against the sub options`() {
        val errors = ports.validate(listOf(mapOf("port" to "70000", "protocol" to "tcp")))
        errors shouldHaveSize 1
        errors.first().code shouldBe ErrorCodes.MAX
        errors.first().field shouldBe "ports[0].port"
    }

    /** What a client posting json numbers sends; the range holds either way. */
    @Test
    fun `a list option bounds a port posted as a number`() {
        ports.validate(listOf(mapOf("port" to 8080, "protocol" to "tcp"))).shouldBeEmpty()

        val errors = ports.validate(listOf(mapOf("port" to 70000, "protocol" to "tcp")))
        errors shouldHaveSize 1
        errors.first().code shouldBe ErrorCodes.MAX
        errors.first().field shouldBe "ports[0].port"
    }

    @Test
    fun `a list option names the item an error came from`() {
        val errors =
            ports.validate(
                listOf(mapOf("port" to "8080", "protocol" to "tcp"), mapOf("port" to "70000", "protocol" to "tcp")),
            )
        errors shouldHaveSize 1
        errors.first().field shouldBe "ports[1].port"
        errors.first().message shouldContain "item 2 of 'ports'"
    }

    @Test
    fun `a list option reports a missing required value of an item`() {
        val errors = ports.validate(listOf(mapOf("protocol" to "tcp")))
        errors shouldHaveSize 1
        errors.first().code shouldBe ErrorCodes.REQUIRED
        errors.first().field shouldBe "ports[0].port"
    }

    /** An unbounded list is what a list is by default: neither end says anything about the count. */
    @Test
    fun `a list option without bounds takes any number of items`() {
        ports.validate(emptyList<Any>()).shouldBeEmpty()
        ports
            .validate(List(5) { mapOf("port" to "${8080 + it}", "protocol" to "tcp") })
            .shouldBeEmpty()
    }

    private val onePort =
        ListConfigurationOption(
            "ports",
            options = listOf(NumberConfigurationOption("port", required = true)),
            minItems = 1,
            maxItems = 1,
        )

    @Test
    fun `a bounded list option accepts a count inside its bounds`() {
        onePort.validate(listOf(mapOf("port" to "8080"))).shouldBeEmpty()
    }

    /**
     * The empty list is the case the minimum exists for, and an empty value is where the base
     * class stops for every other option - so it is checked here rather than left to `required`.
     */
    @Test
    fun `a bounded list option reports a list holding too few items`() {
        val errors = onePort.validate(emptyList<Any>())
        errors shouldHaveSize 1
        errors.first().code shouldBe ErrorCodes.MIN
        errors.first().field shouldBe "ports"
        errors.first().message shouldContain "at least 1 entry"
    }

    @Test
    fun `a bounded list option reports a list holding too many items`() {
        val errors = onePort.validate(listOf(mapOf("port" to "8080"), mapOf("port" to "9090")))
        errors shouldHaveSize 1
        errors.first().code shouldBe ErrorCodes.MAX
        errors.first().field shouldBe "ports"
        errors.first().message shouldContain "at most 1 entry"
    }

    /** Absent is not empty: a minimum says how many entries a posted list holds, not that one was posted. */
    @Test
    fun `a bounded list option leaves an absent value to required`() {
        onePort.validate(null).shouldBeEmpty()
    }

    private val databases =
        ListConfigurationOption(
            "databases",
            listOf(TextConfigurationOption("name", required = true)),
            lists =
                listOf(
                    ListConfigurationOption(
                        "users",
                        listOf(
                            TextConfigurationOption("name", required = true),
                            BooleanConfigurationOption("read"),
                        ),
                    ),
                ),
        )

    @Test
    fun `a list option accepts an item carrying a list of its own`() {
        databases
            .validate(
                listOf(
                    mapOf("name" to "orders", "users" to listOf(mapOf("name" to "reporting", "read" to true))),
                    mapOf("name" to "invoices", "users" to emptyList<Any>()),
                ),
            ).shouldBeEmpty()
    }

    /** The field walks in from the outside, so it says which item of which list went wrong. */
    @Test
    fun `a nested list option names the item of the item an error came from`() {
        val errors =
            databases.validate(
                listOf(
                    mapOf("name" to "orders", "users" to listOf(mapOf("name" to "ok"), mapOf("read" to true))),
                ),
            )

        errors shouldHaveSize 1
        errors.first().code shouldBe ErrorCodes.REQUIRED
        errors.first().field shouldBe "databases[0].users[1].name"
    }

    @Test
    fun `a nested list is a known key of its item`() {
        databases.validate(listOf(mapOf("name" to "orders", "users" to emptyList<Any>()))).shouldBeEmpty()
    }

    @Test
    fun `a list option rejects an unknown key beside a nested list`() {
        val errors = databases.validate(listOf(mapOf("name" to "orders", "bogus" to "x")))
        errors shouldHaveSize 1
        errors.first().code shouldBe ErrorCodes.UNKNOWN_KEY
    }

    @Test
    fun `a list option rejects an unknown key in an item`() {
        val errors = ports.validate(listOf(mapOf("port" to "8080", "protocol" to "tcp", "bogus" to "x")))
        errors shouldHaveSize 1
        errors.first().code shouldBe ErrorCodes.UNKNOWN_KEY
        errors.first().field shouldBe "ports"
    }

    @Test
    fun `a list option rejects an item that is not an object`() {
        val errors = ports.validate(listOf("8080"))
        errors shouldHaveSize 1
        errors.first().code shouldBe ErrorCodes.INVALID_VALUE
    }

    @Test
    fun `a list option rejects a value that is not a list`() {
        val errors = ports.validate(mapOf("port" to "8080"))
        errors shouldHaveSize 1
        errors.first().code shouldBe ErrorCodes.INVALID_VALUE
    }

    @Test
    fun `a non-required list option accepts an empty list`() {
        ports.validate(emptyList<Map<String, Any?>>()).shouldBeEmpty()
    }
}
