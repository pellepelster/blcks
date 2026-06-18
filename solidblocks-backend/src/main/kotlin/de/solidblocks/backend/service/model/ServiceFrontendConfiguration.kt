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
    defaultImpl = CustomConfigurationOption::class,
)
@JsonSubTypes(
    JsonSubTypes.Type(value = TextConfigurationOption::class, name = "text"),
    JsonSubTypes.Type(value = SecretConfigurationOption::class, name = "secret"),
    JsonSubTypes.Type(value = NumberConfigurationOption::class, name = "number"),
    JsonSubTypes.Type(value = ChoiceConfigurationOption::class, name = "choice"),
    JsonSubTypes.Type(value = ListConfigurationOption::class, name = "list"),
    JsonSubTypes.Type(value = KeyValueConfigurationOption::class, name = "keyvalue"),
)
@Schema(
    discriminatorProperty = "type",
    discriminatorMapping = [
        DiscriminatorMapping(value = "text", schema = TextConfigurationOption::class),
        DiscriminatorMapping(value = "secret", schema = SecretConfigurationOption::class),
        DiscriminatorMapping(value = "number", schema = NumberConfigurationOption::class),
        DiscriminatorMapping(value = "choice", schema = ChoiceConfigurationOption::class),
        DiscriminatorMapping(value = "list", schema = ListConfigurationOption::class),
        DiscriminatorMapping(value = "keyvalue", schema = KeyValueConfigurationOption::class),
    ],
)
sealed class ConfigurationOption(
    val name: String,
    /** when `true` the control must hold a value (text/number entered, or at least one selection) */
    val required: Boolean = false,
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
    JsonSubTypes.Type(value = ChoiceConfigurationOption::class, name = "choice"),
)
@Schema(
    discriminatorProperty = "type",
    discriminatorMapping = [
        DiscriminatorMapping(value = "text", schema = TextConfigurationOption::class),
        DiscriminatorMapping(value = "secret", schema = SecretConfigurationOption::class),
        DiscriminatorMapping(value = "number", schema = NumberConfigurationOption::class),
        DiscriminatorMapping(value = "choice", schema = ChoiceConfigurationOption::class),
    ],
)
sealed class SimpleConfigurationOption(
    name: String,
    required: Boolean = false,
) : ConfigurationOption(name, required)

/**
 * text control, not masked
 */
class TextConfigurationOption(
    name: String,
    required: Boolean = false,
) : SimpleConfigurationOption(name, required) {
    override val type = "text"
}

/**
 * masked text control
 */
class SecretConfigurationOption(
    name: String,
    required: Boolean = false,
) : SimpleConfigurationOption(name, required) {
    override val type = "secret"
}

/**
 * control for full non-decimal numbers
 */
class NumberConfigurationOption(
    name: String,
    required: Boolean = false,
) : SimpleConfigurationOption(name, required) {
    override val type = "number"
}

/**
 * a single choice of a [ChoiceConfigurationOption]: `label` is shown in the frontend, `name` is
 * the value written to the produced json
 */
data class DropdownChoice(
    val label: String,
    val name: String,
)

/**
 * how a [ChoiceConfigurationOption] is rendered and whether one or several choices can be picked:
 * `dropdown` is a single-select dropdown, `multi` a checkbox list and `tag` a tag/chip selector;
 * `multi` and `tag` are multi-select
 */
@Suppress("ktlint:standard:enum-entry-name-case")
enum class ChoiceDisplay {
    dropdown,
    multi,
    tag,
}

/**
 * choice control. [display] selects the rendering and selection mode: `dropdown` is single-select
 * and stores the selected choice's `name`; `multi` (checkbox list) and `tag` (tag/chip selector)
 * are multi-select and store the list of selected `name`s
 */
class ChoiceConfigurationOption(
    name: String,
    val choices: List<DropdownChoice>,
    val display: ChoiceDisplay = ChoiceDisplay.dropdown,
    required: Boolean = false,
) : SimpleConfigurationOption(name, required) {
    override val type = "choice"
}

/**
 * models an object list, where each item is displayed as a card containing the options. new cards can be added via a
 * modal dialog and options can be removed via an delete function
 */
class ListConfigurationOption(
    name: String,
    val options: List<SimpleConfigurationOption>,
    required: Boolean = false,
) : ConfigurationOption(name, required) {
    override val type = "list"
}

/**
 * control for an open set of key/value pairs, edited as inline rows. its value is a json object
 * mapping each entered key to its value, e.g. environment variables. [keyLabel] and [valueLabel]
 * are the column captions shown in the frontend
 */
class KeyValueConfigurationOption(
    name: String,
    val keyLabel: String = "Key",
    val valueLabel: String = "Value",
    required: Boolean = false,
) : ConfigurationOption(name, required) {
    override val type = "keyvalue"
}

/**
 * marker option with no built-in implementation: the frontend renders it with a custom control
 * registered under [type]. [type] is a free-form discriminator (not one of the built-in option
 * types) for special cases where a generic option type would not make sense. the produced value is
 * whatever the custom control writes.
 */
class CustomConfigurationOption(
    name: String,
    type: String,
    required: Boolean = false,
) : ConfigurationOption(name, required) {
    override val type: String = type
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

data class ConfigurationWizardStep(
    val id: String,
    val name: String? = null,
    val children: List<ConfigurationOptionContainer>,
)

/**
 * configuration for a service configuration wizard, each `ConfigurationWizardStep` should
 * be a single step in the wizard. the resulting json structure is decoupled from the ui structure:
 * a step/container nests its children under its `name` only when a `name` is set; steps/containers
 * without a `name` are layout-only and add no nesting level (their options are spread into the
 * enclosing level). options always carry a `name`. there is no fallback to `id`, which only names
 * the ui elements.
 * ```
 * {
 *   "<step_name>": {
 *          "<container_name>": {
 *              "<option_name>": "<option_value>"
 *          }
 *    }
 * }
 * ```
 */
data class ServiceFrontendConfigurationCreateWizard(
    val title: String,
    val steps: List<ConfigurationWizardStep>,
)

data class ServiceFrontendConfigurationEditor(
    val title: String,
    val tabs: List<ConfigurationOptionTabContainer>,
)

data class ServiceFrontendConfiguration(
    val type: String,
    val create: ServiceFrontendConfigurationCreateWizard,
    val editor: ServiceFrontendConfigurationEditor,
)
