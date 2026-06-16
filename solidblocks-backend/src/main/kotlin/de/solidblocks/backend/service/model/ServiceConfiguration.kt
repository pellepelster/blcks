package de.solidblocks.backend.service.model

import com.fasterxml.jackson.annotation.JsonSubTypes
import com.fasterxml.jackson.annotation.JsonTypeInfo
import io.swagger.v3.oas.annotations.media.ArraySchema
import io.swagger.v3.oas.annotations.media.DiscriminatorMapping
import io.swagger.v3.oas.annotations.media.Schema

/**
 * the `type` indicates which kind of input control to render on the frontend and acts as the
 * polymorphic discriminator for (de)serialization and the generated OpenAPI schema
 */
@JsonTypeInfo(
    use = JsonTypeInfo.Id.NAME,
    include = JsonTypeInfo.As.EXISTING_PROPERTY,
    property = "type",
    visible = true,
)
@JsonSubTypes(
    JsonSubTypes.Type(value = TextConfigurationOption::class, name = "text"),
    JsonSubTypes.Type(value = SecretConfigurationOption::class, name = "secret"),
    JsonSubTypes.Type(value = NumberConfigurationOption::class, name = "number"),
    JsonSubTypes.Type(value = ListConfigurationOption::class, name = "list"),
)
@Schema(
    discriminatorProperty = "type",
    discriminatorMapping = [
        DiscriminatorMapping(value = "text", schema = TextConfigurationOption::class),
        DiscriminatorMapping(value = "secret", schema = SecretConfigurationOption::class),
        DiscriminatorMapping(value = "number", schema = NumberConfigurationOption::class),
        DiscriminatorMapping(value = "list", schema = ListConfigurationOption::class),
    ],
)
sealed class ConfigurationOption(
    val id: String,
    val name: String,
) {
    abstract val type: String
}

@JsonTypeInfo(
    use = JsonTypeInfo.Id.NAME,
    include = JsonTypeInfo.As.EXISTING_PROPERTY,
    property = "type",
    visible = true,
)
@JsonSubTypes(
    JsonSubTypes.Type(value = TextConfigurationOption::class, name = "text"),
    JsonSubTypes.Type(value = SecretConfigurationOption::class, name = "secret"),
    JsonSubTypes.Type(value = NumberConfigurationOption::class, name = "number"),
)
@Schema(
    discriminatorProperty = "type",
    discriminatorMapping = [
        DiscriminatorMapping(value = "text", schema = TextConfigurationOption::class),
        DiscriminatorMapping(value = "secret", schema = SecretConfigurationOption::class),
        DiscriminatorMapping(value = "number", schema = NumberConfigurationOption::class),
    ],
)
sealed class SimpleConfigurationOption(
    id: String,
    name: String,
) : ConfigurationOption(id, name)

/**
 * text control, not masked
 */
class TextConfigurationOption(
    id: String,
    name: String,
) : SimpleConfigurationOption(id, name) {
    override val type = "text"
}

/**
 * masked text control
 */
class SecretConfigurationOption(
    id: String,
    name: String,
) : SimpleConfigurationOption(id, name) {
    override val type = "secret"
}

/**
 * control for full non-decimal numbers
 */
class NumberConfigurationOption(
    id: String,
    name: String,
) : SimpleConfigurationOption(id, name) {
    override val type = "number"
}

/**
 * models an object list, where each item is displayed as a card containing the options. new cards can be added via a
 * modal dialog and options can be removed via an delete function
 */
class ListConfigurationOption(
    id: String,
    name: String,
    val options: List<SimpleConfigurationOption>,
) : ConfigurationOption(id, name) {
    override val type = "list"
}

@Suppress("ktlint:standard:enum-entry-name-case")
enum class ConfigurationOptionContainerType {
    horizontal,
    vertical,
    tabs,
}

class ConfigurationOptionContainer(
    val id: String,
    val type: ConfigurationOptionContainerType,
    val name: String? = null,
    val options: List<ConfigurationOption> = emptyList(),
    @get:ArraySchema(schema = Schema(ref = "#/components/schemas/ConfigurationOptionContainer"))
    val children: List<ConfigurationOptionContainer> = emptyList(),
)

class ConfigurationOptionTabContainer(
    val id: String,
    val name: String? = null,
    @get:ArraySchema(schema = Schema(ref = "#/components/schemas/ConfigurationOptionContainer"))
    val children: List<ConfigurationOptionContainer> = emptyList(),
)

data class ServiceConfigurationWizardStep(
    val id: String,
    val name: String? = null,
    val options: List<ConfigurationOptionContainer>,
)

/**
 * configuration for a service configuration wizard, each `ServiceConfigurationWizardStep` should
 * be a single step in the wizard. the resulting json structure is decoupled from the ui structure:
 * a step/container nests its children under its `name` only when a `name` is set; steps/containers
 * without a `name` are layout-only and add no nesting level (their options are spread into the
 * enclosing level). options always carry a `name`. there is no fallback to `id`, which only names
 * the ui elements.
 * ```
 * {
 *   "<step_name>": {
 *          "<container_name>": {
 *              "<option_name>": {
 *                  "value": "<option_value>"
 *              }
 *          }
 *    }
 * }
 * ```
 */
data class ServiceConfigurationCreateWizard(
    val title: String,
    val steps: List<ServiceConfigurationWizardStep>,
)

data class ServiceConfigurationEditor(
    val title: String,
    val tabs: List<ConfigurationOptionTabContainer>,
)

data class ServiceConfiguration(
    val type: String,
    val create: ServiceConfigurationCreateWizard,
    val editor: ServiceConfigurationEditor,
)
