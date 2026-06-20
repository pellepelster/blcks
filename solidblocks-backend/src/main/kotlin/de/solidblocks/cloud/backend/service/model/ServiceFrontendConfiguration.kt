package de.solidblocks.cloud.backend.service.model

import com.fasterxml.jackson.annotation.JsonSubTypes
import com.fasterxml.jackson.annotation.JsonTypeInfo
import de.solidblocks.cloud.backend.error.ErrorMessage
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
    /** the option's key in the produced configuration json */
    val attribute: String,
    /** when `true` the control must hold a value (text/number entered, or at least one selection) */
    val required: Boolean = false,
    /** display label; the frontend defaults it to [attribute] with its first letter uppercased when null */
    val title: String? = null,
    /** optional descriptive text the frontend renders under the label */
    val description: String? = null,
    /** declarative rules run server-side and (serialized) re-used by the frontend for early feedback */
    val validators: List<Validator>? = null,
) {
    abstract val type: String

    /**
     * Validates a posted [value] for this option, returning the collected field errors (empty list =
     * valid). Enforces [required], runs the declared [validators], then the control's own
     * [validateValue]. Called via [ServiceFrontendConfigurationCreateWizard.validate] /
     * [ServiceFrontendConfigurationEditor.validate], which resolve the value first.
     */
    fun validate(value: Any?): List<ErrorMessage> =
        buildList {
            if (value.isEmptyConfigValue()) {
                if (required) add(ErrorMessage("REQUIRED", attribute, "'$attribute' is required"))
                return@buildList
            }
            validators.orEmpty().forEach { it.validate(attribute, value)?.let(::add) }
            addAll(validateValue(value))
        }

    /** Control-specific validation of a non-empty [value]; defaults to none. Overridden by e.g. choices. */
    protected open fun validateValue(value: Any?): List<ErrorMessage> = emptyList()
}

/** Whether a posted configuration [value] counts as "no value": null, a blank string, or an empty collection/map. */
private fun Any?.isEmptyConfigValue(): Boolean =
    when (this) {
        null -> true
        is String -> isBlank()
        is Collection<*> -> isEmpty()
        is Map<*, *> -> isEmpty()
        else -> false
    }

/**
 * Marker implemented by every option type, declaring the value type [T] its control produces. A
 * service reads the posted json type-safely through [ServiceFrontendConfigurationCreateWizard.valueOf]
 * / [ServiceFrontendConfigurationEditor.valueOf], which resolve an option's value while descending
 * the nesting an attributed step or container introduces. Kept off [ConfigurationOption] itself so
 * the OpenAPI schema stays free of the erased type parameter.
 */
interface Typed<out T>

/**
 * Reads [option]'s value from a [configuration] posted for this create wizard, descending the json
 * nesting an attributed step or the option's direct container introduces (see the nesting rule on
 * [ServiceFrontendConfigurationCreateWizard]). Returns `null` when [option] is not part of this
 * wizard or its value is absent; e.g. `wizard.valueOf(configuration, PostgresService.version)` is a
 * `String?`.
 */
fun <T, O> ServiceFrontendConfigurationCreateWizard.valueOf(
    configuration: Map<String, Any?>,
    option: O,
): T? where O : ConfigurationOption, O : Typed<T> {
    val path = pathOf(option) ?: return null
    @Suppress("UNCHECKED_CAST")
    return descend(configuration, path)?.get(option.attribute) as T?
}

/** Editor counterpart of [ServiceFrontendConfigurationCreateWizard.valueOf], resolving against the tabs. */
fun <T, O> ServiceFrontendConfigurationEditor.valueOf(
    configuration: Map<String, Any?>,
    option: O,
): T? where O : ConfigurationOption, O : Typed<T> {
    val path = pathOf(option) ?: return null
    @Suppress("UNCHECKED_CAST")
    return descend(configuration, path)?.get(option.attribute) as T?
}

/**
 * Validates [option]'s value from a [configuration] posted for this create wizard, resolving the value
 * with the same nesting rules as [valueOf] and delegating to the control's own [ConfigurationOption.validate].
 * Returns an empty list when [option] is not part of this wizard.
 */
fun ServiceFrontendConfigurationCreateWizard.validate(
    configuration: Map<String, Any?>,
    option: ConfigurationOption,
): List<ErrorMessage> {
    val path = pathOf(option) ?: return emptyList()
    return option.validate(descend(configuration, path)?.get(option.attribute))
}

/** Editor counterpart of [ServiceFrontendConfigurationCreateWizard.validate], resolving against the tabs. */
fun ServiceFrontendConfigurationEditor.validate(
    configuration: Map<String, Any?>,
    option: ConfigurationOption,
): List<ErrorMessage> {
    val path = pathOf(option) ?: return emptyList()
    return option.validate(descend(configuration, path)?.get(option.attribute))
}

/** The json nesting keys leading to [option] within this wizard, or `null` when it is not part of it. */
private fun ServiceFrontendConfigurationCreateWizard.pathOf(option: ConfigurationOption): List<String>? =
    steps.firstNotNullOfOrNull { sectionPath(it.attribute, it.children, option) }

/** The json nesting keys leading to [option] within this editor, or `null` when it is not part of it. */
private fun ServiceFrontendConfigurationEditor.pathOf(option: ConfigurationOption): List<String>? =
    tabs.firstNotNullOfOrNull { sectionPath(it.attribute, it.children, option) }

/**
 * The nesting key path `[sectionAttribute?, directContainerAttribute?]` for [option] within a section's
 * (possibly nested) [containers], or `null` when [option] is not among them. An empty list means the
 * option lands at the top level (layout-only step and container).
 */
private fun sectionPath(
    sectionAttribute: String?,
    containers: List<ConfigurationOptionContainer>,
    option: ConfigurationOption,
): List<String>? {
    val container =
        flattenContainers(containers).firstOrNull { c -> c.options.any { it === option } } ?: return null
    return listOfNotNull(sectionAttribute, container.attribute)
}

/** Descends [configuration] along the nesting [path]; `null` when a level is missing or not a json object. */
private fun descend(
    configuration: Map<String, Any?>,
    path: List<String>,
): Map<String, Any?>? = path.fold(configuration as Map<String, Any?>?) { level, key -> level?.get(key) as? Map<String, Any?> }

/** Depth-first flattening of a container forest; child containers nest under the same section level. */
private fun flattenContainers(containers: List<ConfigurationOptionContainer>): List<ConfigurationOptionContainer> =
    containers.flatMap { listOf(it) + flattenContainers(it.children) }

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
    attribute: String,
    required: Boolean = false,
    title: String? = null,
    description: String? = null,
    validators: List<Validator>? = null,
) : ConfigurationOption(attribute, required, title, description, validators)

/**
 * text control, not masked
 */
class TextConfigurationOption(
    attribute: String,
    required: Boolean = false,
    title: String? = null,
    description: String? = null,
    validators: List<Validator>? = null,
) : SimpleConfigurationOption(attribute, required, title, description, validators),
    Typed<String> {
    override val type = "text"
}

/**
 * masked text control
 */
class SecretConfigurationOption(
    attribute: String,
    required: Boolean = false,
    title: String? = null,
    description: String? = null,
    validators: List<Validator>? = null,
) : SimpleConfigurationOption(attribute, required, title, description, validators),
    Typed<String> {
    override val type = "secret"
}

/**
 * control for full non-decimal numbers; its value is posted as the entered string
 */
class NumberConfigurationOption(
    attribute: String,
    required: Boolean = false,
    title: String? = null,
    description: String? = null,
    validators: List<Validator>? = null,
) : SimpleConfigurationOption(attribute, required, title, description, validators),
    Typed<String> {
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
 * and stores the selected choice's `name` (a `String`); `multi` (checkbox list) and `tag` (tag/chip
 * selector) are multi-select and store the list of selected `name`s (a `List<String>`).
 *
 * Use the [dropdown], [multi] and [tag] factories so the produced value type [T] is fixed to match
 * the selection mode.
 */
class ChoiceConfigurationOption<out T> private constructor(
    attribute: String,
    val choices: List<DropdownChoice>,
    val display: ChoiceDisplay,
    required: Boolean,
    title: String?,
    description: String?,
) : SimpleConfigurationOption(attribute, required, title, description),
    Typed<T> {
    override val type = "choice"

    /** Every selected `name` (the single dropdown value, or each multi/tag value) must be one of [choices]. */
    override fun validateValue(value: Any?): List<ErrorMessage> {
        val allowed = choices.map { it.name }.toSet()
        val selected = if (value is List<*>) value.map { it.toString() } else listOf(value.toString())
        return selected.filter { it !in allowed }.map {
            ErrorMessage("INVALID_CHOICE", attribute, "'$it' is not a valid choice for '$attribute'")
        }
    }

    companion object {
        /** single-select dropdown; its value is the selected choice's `name`. */
        fun dropdown(
            attribute: String,
            choices: List<DropdownChoice>,
            required: Boolean = false,
            title: String? = null,
            description: String? = null,
        ): ChoiceConfigurationOption<String> =
            ChoiceConfigurationOption(attribute, choices, ChoiceDisplay.dropdown, required, title, description)

        /** multi-select checkbox list; its value is the list of selected `name`s. */
        fun multi(
            attribute: String,
            choices: List<DropdownChoice>,
            required: Boolean = false,
            title: String? = null,
            description: String? = null,
        ): ChoiceConfigurationOption<List<String>> =
            ChoiceConfigurationOption(attribute, choices, ChoiceDisplay.multi, required, title, description)

        /** multi-select tag/chip selector; its value is the list of selected `name`s. */
        fun tag(
            attribute: String,
            choices: List<DropdownChoice>,
            required: Boolean = false,
            title: String? = null,
            description: String? = null,
        ): ChoiceConfigurationOption<List<String>> =
            ChoiceConfigurationOption(attribute, choices, ChoiceDisplay.tag, required, title, description)
    }
}

/**
 * models an object list, where each item is displayed as a card containing the options. new cards can be added via a
 * modal dialog and options can be removed via an delete function
 */
class ListConfigurationOption(
    attribute: String,
    val options: List<SimpleConfigurationOption>,
    required: Boolean = false,
    title: String? = null,
    description: String? = null,
) : ConfigurationOption(attribute, required, title, description),
    Typed<List<Map<String, Any?>>> {
    override val type = "list"
}

/**
 * control for an open set of key/value pairs, edited as inline rows. its value is a json object
 * mapping each entered key to its value, e.g. environment variables. [keyLabel] and [valueLabel]
 * are the column captions shown in the frontend
 */
class KeyValueConfigurationOption(
    attribute: String,
    val keyLabel: String = "Key",
    val valueLabel: String = "Value",
    required: Boolean = false,
    title: String? = null,
    description: String? = null,
) : ConfigurationOption(attribute, required, title, description),
    Typed<Map<String, String>> {
    override val type = "keyvalue"
}

/**
 * marker option with no built-in implementation: the frontend renders it with a custom control
 * registered under [type]. [type] is a free-form discriminator (not one of the built-in option
 * types) for special cases where a generic option type would not make sense. the produced value is
 * whatever the custom control writes, so it is typed as `Any?` (dynamic).
 */
class CustomConfigurationOption(
    attribute: String,
    type: String,
    required: Boolean = false,
    title: String? = null,
    description: String? = null,
) : ConfigurationOption(attribute, required, title, description),
    Typed<Any?> {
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
    /** display title; the frontend defaults it to [id] with its first letter uppercased when null */
    val title: String? = null,
    /** optional descriptive text the frontend renders under the title */
    val description: String? = null,
    val attribute: String? = null,
    val options: List<ConfigurationOption> = emptyList(),
    @get:ArraySchema(schema = Schema(ref = "#/components/schemas/ConfigurationOptionContainer"))
    val children: List<ConfigurationOptionContainer> = emptyList(),
)

class ConfigurationOptionTabContainer(
    val id: String,
    /** display title; the frontend defaults it to [id] with its first letter uppercased when null */
    val title: String? = null,
    /** optional descriptive text the frontend renders under the title */
    val description: String? = null,
    val attribute: String? = null,
    @get:ArraySchema(schema = Schema(ref = "#/components/schemas/ConfigurationOptionContainer"))
    val children: List<ConfigurationOptionContainer> = emptyList(),
)

data class ConfigurationWizardStep(
    val id: String,
    /** display title; the frontend defaults it to [id] with its first letter uppercased when null */
    val title: String? = null,
    /** optional descriptive text the frontend renders under the title */
    val description: String? = null,
    val attribute: String? = null,
    val children: List<ConfigurationOptionContainer>,
)

/**
 * configuration for a service configuration wizard, each `ConfigurationWizardStep` should
 * be a single step in the wizard. the resulting json structure is decoupled from the ui structure:
 * a step/container nests its children under its `attribute` only when an `attribute` is set;
 * steps/containers without an `attribute` are layout-only and add no nesting level (their options
 * are spread into the enclosing level). options always carry an `attribute`. there is no fallback to `id`,
 * which only names the ui elements.
 * ```
 * {
 *   "<step_attribute>": {
 *          "<container_attribute>": {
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
