package de.solidblocks.cloud.controller.tenant.register

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/** The language a registration stores on the Keycloak user, from `Accept-Language`. */
class EmailLocaleTest {
    @Test
    fun `takes the first language that Keycloak has texts for`() {
        emailLocale("de") shouldBe "de"
        emailLocale("de-DE,de;q=0.9,en;q=0.8") shouldBe "de"
        emailLocale("fr-FR,fr;q=0.9,en;q=0.5") shouldBe "en"
        emailLocale("en-US") shouldBe "en"
    }

    @Test
    fun `answers null for no header, an unknown language and a header that does not parse`() {
        emailLocale(null) shouldBe null
        emailLocale("") shouldBe null
        emailLocale("fr") shouldBe null
        emailLocale("de;q=nope") shouldBe null
    }
}
