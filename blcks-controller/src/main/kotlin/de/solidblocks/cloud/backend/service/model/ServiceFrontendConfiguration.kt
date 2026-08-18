package de.solidblocks.cloud.backend.service.model

import com.fasterxml.jackson.annotation.JsonSubTypes
import com.fasterxml.jackson.annotation.JsonTypeInfo
import de.solidblocks.base.ErrorMessage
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
    JsonSubTypes.Type(value = BooleanConfigurationOption::class, name = "boolean"),
    JsonSubTypes.Type(value = ChoiceConfigurationOption::class, name = "choice"),
    JsonSubTypes.Type(value = ListConfigurationOption::class, name = "list"),
    JsonSubTypes.Type(value = KeyValueConfigurationOption::class, name = "keyvalue"),
    JsonSubTypes.Type(value = TypedKeyValueConfigurationOption::class, name = "typedkeyvalue"),
    JsonSubTypes.Type(value = EntityListConfigurationOption::class, name = "entitylist"),
)
@Schema(
    discriminatorProperty = "type",
    discriminatorMapping = [
        DiscriminatorMapping(value = "text", schema = TextConfigurationOption::class),
        DiscriminatorMapping(value = "secret", schema = SecretConfigurationOption::class),
        DiscriminatorMapping(value = "number", schema = NumberConfigurationOption::class),
        DiscriminatorMapping(value = "boolean", schema = BooleanConfigurationOption::class),
        DiscriminatorMapping(value = "choice", schema = ChoiceConfigurationOption::class),
        DiscriminatorMapping(value = "list", schema = ListConfigurationOption::class),
        DiscriminatorMapping(value = "keyvalue", schema = KeyValueConfigurationOption::class),
        DiscriminatorMapping(value = "typedkeyvalue", schema = TypedKeyValueConfigurationOption::class),
        DiscriminatorMapping(value = "entitylist", schema = EntityListConfigurationOption::class),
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
    /** when `true` the control is rendered disabled; its stored value is shown and posted back unchanged */
    val readonly: Boolean = false,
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
 * wizard or its value is absent; e.g. `wizard.valueOf(configuration, versionOption)` for a
 * `ChoiceConfigurationOption` is a `String?`.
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

/** Editor counterpart of [ServiceFrontendConfigurationCreateWizard.validate], resolving against the sections. */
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

/**
 * The json nesting keys leading to [option] within this editor, or `null` when it is not part of it.
 * A section container's `attribute` nests the whole section (like a step's attribute); options
 * directly on the section container add no further key, child containers nest under their own.
 */
private fun ServiceFrontendConfigurationEditor.pathOf(option: ConfigurationOption): List<String>? =
    sections.firstNotNullOfOrNull { section ->
        if (section.options.any { it === option }) {
            listOfNotNull(section.attribute)
        } else {
            sectionPath(section.attribute, section.children, option)
        }
    }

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
    JsonSubTypes.Type(value = BooleanConfigurationOption::class, name = "boolean"),
    JsonSubTypes.Type(value = ChoiceConfigurationOption::class, name = "choice"),
)
@Schema(
    discriminatorProperty = "type",
    discriminatorMapping = [
        DiscriminatorMapping(value = "text", schema = TextConfigurationOption::class),
        DiscriminatorMapping(value = "secret", schema = SecretConfigurationOption::class),
        DiscriminatorMapping(value = "number", schema = NumberConfigurationOption::class),
        DiscriminatorMapping(value = "boolean", schema = BooleanConfigurationOption::class),
        DiscriminatorMapping(value = "choice", schema = ChoiceConfigurationOption::class),
    ],
)
sealed class SimpleConfigurationOption(
    attribute: String,
    required: Boolean = false,
    title: String? = null,
    description: String? = null,
    validators: List<Validator>? = null,
    readonly: Boolean = false,
) : ConfigurationOption(attribute, required, title, description, validators, readonly)

/**
 * text control, not masked
 */
class TextConfigurationOption(
    attribute: String,
    required: Boolean = false,
    title: String? = null,
    description: String? = null,
    validators: List<Validator>? = null,
    readonly: Boolean = false,
) : SimpleConfigurationOption(attribute, required, title, description, validators, readonly),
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
 * on/off switch control; its value is posted as a json boolean
 */
class BooleanConfigurationOption(
    attribute: String,
    required: Boolean = false,
    title: String? = null,
    description: String? = null,
    validators: List<Validator>? = null,
    readonly: Boolean = false,
) : SimpleConfigurationOption(attribute, required, title, description, validators, readonly),
    Typed<Boolean> {
    override val type = "boolean"

    override fun validateValue(value: Any?): List<ErrorMessage> =
        if (value is Boolean) {
            emptyList()
        } else {
            listOf(ErrorMessage("INVALID_BOOLEAN", attribute, "'$attribute' must be a boolean"))
        }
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
 * `dropdown` is a single-select dropdown, `card` a single-select grid of selectable cards,
 * `multi` a checkbox list and `tag` a tag/chip selector; `multi` and `tag` are multi-select
 */
@Suppress("ktlint:standard:enum-entry-name-case")
enum class ChoiceDisplay {
    dropdown,
    card,
    multi,
    tag,
}

/**
 * choice control. [display] selects the rendering and selection mode: `dropdown` and `card` (card
 * grid) are single-select and store the selected choice's `name` (a `String`); `multi` (checkbox
 * list) and `tag` (tag/chip selector) are multi-select and store the list of selected `name`s (a
 * `List<String>`).
 *
 * Use the [dropdown], [card], [multi] and [tag] factories so the produced value type [T] is fixed
 * to match the selection mode.
 */
class ChoiceConfigurationOption<out T> private constructor(
    attribute: String,
    val choices: List<DropdownChoice>,
    val display: ChoiceDisplay,
    required: Boolean,
    title: String?,
    description: String?,
    readonly: Boolean = false,
) : SimpleConfigurationOption(attribute, required, title, description, readonly = readonly),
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
            readonly: Boolean = false,
        ): ChoiceConfigurationOption<String> =
            ChoiceConfigurationOption(attribute, choices, ChoiceDisplay.dropdown, required, title, description, readonly)

        /** single-select card grid; its value is the selected choice's `name`. */
        fun card(
            attribute: String,
            choices: List<DropdownChoice>,
            required: Boolean = false,
            title: String? = null,
            description: String? = null,
        ): ChoiceConfigurationOption<String> =
            ChoiceConfigurationOption(attribute, choices, ChoiceDisplay.card, required, title, description)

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
 * key/value control over a predefined key set, edited as inline rows: each entry's key is picked
 * from [keys] (an entry's key is the key option's `attribute`, its display label the key option's
 * `title` falling back to the raw key) and its value control follows that key's option type
 * (text/secret/number/boolean/choice; choice keys should use the `dropdown` display). its value is
 * a json object mapping each picked key to its typed value
 */
class TypedKeyValueConfigurationOption(
    attribute: String,
    val keys: List<SimpleConfigurationOption>,
    val keyLabel: String = "Key",
    val valueLabel: String = "Value",
    required: Boolean = false,
    title: String? = null,
    description: String? = null,
) : ConfigurationOption(attribute, required, title, description),
    Typed<Map<String, Any?>> {
    override val type = "typedkeyvalue"

    /** every entry's key must be one of [keys]; each value is validated by its key's own option */
    override fun validateValue(value: Any?): List<ErrorMessage> {
        if (value !is Map<*, *>) {
            return listOf(ErrorMessage("INVALID_VALUE", attribute, "'$attribute' must be a json object"))
        }
        val byAttribute = keys.associateBy { it.attribute }
        return value.entries.flatMap { (key, entryValue) ->
            byAttribute[key.toString()]?.validate(entryValue)
                ?: listOf(ErrorMessage("UNKNOWN_KEY", attribute, "'$key' is not a valid key for '$attribute'"))
        }
    }
}

/**
 * multi-select over another entity kind: the frontend renders a tag/chip selector whose choices
 * come from the entity source registered under [entity] (e.g. "domains"); its value is the list
 * of selected entity ids. the generic option only knows the ids - validating them (existence,
 * visibility) is the owning service manager's concern
 */
class EntityListConfigurationOption(
    attribute: String,
    /** key of the frontend entity source supplying the pickable entities */
    val entity: String,
    required: Boolean = false,
    title: String? = null,
    description: String? = null,
    readonly: Boolean = false,
) : ConfigurationOption(attribute, required, title, description, readonly = readonly),
    Typed<List<String>> {
    override val type = "entitylist"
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

/**
 * configuration for a service editor: each [ConfigurationOptionContainer] in [sections] is
 * rendered as a stacked section. the json nesting rule matches the create wizard - a section
 * container nests its content under its `attribute` only when one is set.
 */
data class ServiceFrontendConfigurationEditor(
    val title: String,
    val sections: List<ConfigurationOptionContainer>,
)

data class ServiceFrontendConfiguration(
    val type: String,
    val create: ServiceFrontendConfigurationCreateWizard,
    val editor: ServiceFrontendConfigurationEditor,
)
