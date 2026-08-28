package de.solidblocks.cloud.backend.service.model

import com.fasterxml.jackson.annotation.JsonSubTypes
import com.fasterxml.jackson.annotation.JsonTypeInfo
import de.solidblocks.base.ErrorCodes
import de.solidblocks.base.ErrorMessage
import io.swagger.v3.oas.annotations.media.ArraySchema
import io.swagger.v3.oas.annotations.media.DiscriminatorMapping
import io.swagger.v3.oas.annotations.media.Schema
import java.util.UUID

/** the `type` indicates which kind of input control to render on the frontend */
@JsonTypeInfo(
    use = JsonTypeInfo.Id.NAME,
    include = JsonTypeInfo.As.EXISTING_PROPERTY,
    property = "type",
    visible = true,
    defaultImpl = CustomConfigurationOption::class,
)
@JsonSubTypes(
    JsonSubTypes.Type(value = TextConfigurationOption::class, name = "text"),
    JsonSubTypes.Type(value = NumberConfigurationOption::class, name = "number"),
    JsonSubTypes.Type(value = BooleanConfigurationOption::class, name = "boolean"),
    JsonSubTypes.Type(value = ChoiceConfigurationOption::class, name = "choice"),
    JsonSubTypes.Type(value = ListConfigurationOption::class, name = "list"),
    JsonSubTypes.Type(value = KeyValueConfigurationOption::class, name = "keyvalue"),
    JsonSubTypes.Type(value = TypedKeyValueConfigurationOption::class, name = "typedkeyvalue"),
    JsonSubTypes.Type(value = EntityListConfigurationOption::class, name = "entitylist"),
    JsonSubTypes.Type(value = ArtifactConfigurationOption::class, name = "artifact"),
    JsonSubTypes.Type(value = ServiceLinkConfigurationOption::class, name = "servicelink"),
)
@Schema(
    discriminatorProperty = "type",
    discriminatorMapping = [
        DiscriminatorMapping(value = "text", schema = TextConfigurationOption::class),
        DiscriminatorMapping(value = "number", schema = NumberConfigurationOption::class),
        DiscriminatorMapping(value = "boolean", schema = BooleanConfigurationOption::class),
        DiscriminatorMapping(value = "choice", schema = ChoiceConfigurationOption::class),
        DiscriminatorMapping(value = "list", schema = ListConfigurationOption::class),
        DiscriminatorMapping(value = "keyvalue", schema = KeyValueConfigurationOption::class),
        DiscriminatorMapping(value = "typedkeyvalue", schema = TypedKeyValueConfigurationOption::class),
        DiscriminatorMapping(value = "entitylist", schema = EntityListConfigurationOption::class),
        DiscriminatorMapping(value = "artifact", schema = ArtifactConfigurationOption::class),
        DiscriminatorMapping(value = "servicelink", schema = ServiceLinkConfigurationOption::class),
    ],
)
sealed class ConfigurationOption(
    /** the option's key in the produced configuration json */
    val attribute: String,
    val required: Boolean = false,
    /** display label; the frontend defaults it to [attribute] with its first letter uppercased when null */
    val title: String? = null,
    val description: String? = null,
    /** declarative rules run server-side and (serialized) re-used by the frontend for early feedback */
    val validators: List<Validator>? = null,
    /** when `true` the control is rendered disabled; its stored value is shown and posted back unchanged */
    val readonly: Boolean = false,
) {
    abstract val type: String

    fun validate(value: Any?): List<ErrorMessage> =
        buildList {
            if (value.isEmptyConfigValue()) {
                if (required) add(ErrorMessage(ErrorCodes.REQUIRED, attribute, "'$attribute' is required"))
                return@buildList
            }
            validators.orEmpty().forEach { it.validate(attribute, value)?.let(::add) }
            addAll(validateValue(value))
        }

    protected open fun validateValue(value: Any?): List<ErrorMessage> = emptyList()
}

private fun Any?.isEmptyConfigValue(): Boolean =
    when (this) {
        null -> true
        is String -> isBlank()
        is Collection<*> -> isEmpty()
        is Map<*, *> -> isEmpty()
        else -> false
    }

/**
 * Declares the value type [T] an option's control produces. Kept off [ConfigurationOption] itself so
 * the OpenAPI schema stays free of the erased type parameter.
 */
interface Typed<out T>

/**
 * Reads [option]'s value, descending the json nesting an attributed step or the option's direct
 * container introduces (see the nesting rule on [ServiceFrontendConfigurationCreateWizard]).
 */
fun <T, O> ServiceFrontendConfigurationCreateWizard.valueOf(
    configuration: Map<String, Any?>,
    option: O,
): T? where O : ConfigurationOption, O : Typed<T> {
    val path = pathOf(option) ?: return null
    @Suppress("UNCHECKED_CAST")
    return descend(configuration, path)?.get(option.attribute) as T?
}

fun <T, O> ServiceFrontendConfigurationEditor.valueOf(
    configuration: Map<String, Any?>,
    option: O,
): T? where O : ConfigurationOption, O : Typed<T> {
    val path = pathOf(option) ?: return null
    @Suppress("UNCHECKED_CAST")
    return descend(configuration, path)?.get(option.attribute) as T?
}

fun ServiceFrontendConfigurationCreateWizard.validate(
    configuration: Map<String, Any?>,
    option: ConfigurationOption,
): List<ErrorMessage> {
    val path = pathOf(option) ?: return emptyList()
    return option.validate(descend(configuration, path)?.get(option.attribute))
}

fun ServiceFrontendConfigurationEditor.validate(
    configuration: Map<String, Any?>,
    option: ConfigurationOption,
): List<ErrorMessage> {
    val path = pathOf(option) ?: return emptyList()
    return option.validate(descend(configuration, path)?.get(option.attribute))
}

/** Every artifact option the editor renders, at any nesting depth. */
fun ServiceFrontendConfigurationEditor.artifactOptions(): List<ArtifactConfigurationOption> =
    sections
        .flatMap { listOf(it) + flattenContainers(it.children) }
        .flatMap { it.options }
        .filterIsInstance<ArtifactConfigurationOption>()

/** Every artifact option the create wizard declares; there must be none (see ServiceManagerRegistry). */
fun ServiceFrontendConfigurationCreateWizard.artifactOptions(): List<ArtifactConfigurationOption> =
    steps
        .flatMap { flattenContainers(it.children) }
        .flatMap { it.options }
        .filterIsInstance<ArtifactConfigurationOption>()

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
 * The nesting key path `[sectionAttribute?, directContainerAttribute?]` for [option], or `null` when it
 * is not among [containers]. An empty list means the option lands at the top level.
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

private fun descend(
    configuration: Map<String, Any?>,
    path: List<String>,
): Map<String, Any?>? = path.fold(configuration as Map<String, Any?>?) { level, key -> level?.get(key) as? Map<String, Any?> }

/** Depth-first; child containers nest under the same section level. */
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
    JsonSubTypes.Type(value = NumberConfigurationOption::class, name = "number"),
    JsonSubTypes.Type(value = BooleanConfigurationOption::class, name = "boolean"),
    JsonSubTypes.Type(value = ChoiceConfigurationOption::class, name = "choice"),
)
@Schema(
    discriminatorProperty = "type",
    discriminatorMapping = [
        DiscriminatorMapping(value = "text", schema = TextConfigurationOption::class),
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

/** control for full non-decimal numbers */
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
            listOf(ErrorMessage(ErrorCodes.INVALID_BOOLEAN, attribute, "'$attribute' must be a boolean"))
        }
}

/**
 * a single choice of a [ChoiceConfigurationOption]: `label` is shown in the frontend, `name` is the
 * value written to the produced json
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
 * choice control; [display] selects the rendering and selection mode. Use the [dropdown], [card],
 * [multi] and [tag] factories so the produced value type [T] matches the selection mode.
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

    override fun validateValue(value: Any?): List<ErrorMessage> {
        val allowed = choices.map { it.name }.toSet()
        val selected = if (value is List<*>) value.map { it.toString() } else listOf(value.toString())
        return selected.filter { it !in allowed }.map {
            ErrorMessage(ErrorCodes.INVALID_CHOICE, attribute, "'$it' is not a valid choice for '$attribute'")
        }
    }

    companion object {
        fun dropdown(
            attribute: String,
            choices: List<DropdownChoice>,
            required: Boolean = false,
            title: String? = null,
            description: String? = null,
            readonly: Boolean = false,
        ): ChoiceConfigurationOption<String> =
            ChoiceConfigurationOption(attribute, choices, ChoiceDisplay.dropdown, required, title, description, readonly)

        fun card(
            attribute: String,
            choices: List<DropdownChoice>,
            required: Boolean = false,
            title: String? = null,
            description: String? = null,
        ): ChoiceConfigurationOption<String> =
            ChoiceConfigurationOption(attribute, choices, ChoiceDisplay.card, required, title, description)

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
 * object list, each item displayed as a card containing the options; new cards are added via a modal
 * dialog and removed via a delete function
 */
class ListConfigurationOption(
    attribute: String,
    val options: List<SimpleConfigurationOption>,
    required: Boolean = false,
    title: String? = null,
    description: String? = null,
    /**
     * How an item's card is labelled: `{attribute}` placeholders are replaced with that
     * sub-option's value (e.g. `"{port}/{protocol}"`). Null lists every sub-option as
     * `attribute: value`, which stays readable for items the caller has no phrasing for.
     */
    val summary: String? = null,
    /**
     * Lists of its own each item carries - the users of a database, say. A separate property from
     * [options] rather than a wider element type for both, because the two are rendered in
     * different places: [options] is what the add dialog asks for and what [summary] is built
     * from, and these are shown in the item's card underneath it. Nesting one dialog inside
     * another is what that avoids.
     *
     * It also keeps out what has no business in an item: an artifact option nested here would
     * never be seen by `artifactOptions()`, which walks containers and not list items, and would
     * slip past the check that refuses an artifact in a create wizard.
     */
    @get:ArraySchema(schema = Schema(ref = "#/components/schemas/ListConfigurationOption"))
    val lists: List<ListConfigurationOption> = emptyList(),
) : ConfigurationOption(attribute, required, title, description),
    Typed<List<Map<String, Any?>>> {
    override val type = "list"

    /**
     * Items are validated by the sub-options they are made of, so a rule declared once holds on
     * the client and here. Rules *across* items - no duplicates, no overlap - belong to the
     * service that knows what the items mean.
     *
     * A sub-option's error is re-filed under the item it came from, `ports[0].port`. Its own
     * attribute is only unique inside the item: a list of databases each with a `name` sits in
     * the same editor as the service's own `name`, and an error carrying the bare attribute would
     * be rendered against whichever field the console happens to bind that name to.
     */
    override fun validateValue(value: Any?): List<ErrorMessage> {
        if (value !is List<*>) {
            return listOf(ErrorMessage(ErrorCodes.INVALID_VALUE, attribute, "'$attribute' must be a json array"))
        }
        return value.flatMapIndexed { index, item ->
            if (item !is Map<*, *>) {
                listOf(ErrorMessage(ErrorCodes.INVALID_VALUE, attribute, "item ${index + 1} of '$attribute' must be a json object"))
            } else {
                val known = (options + lists).map { it.attribute }.toSet()
                (options + lists).flatMap { option -> option.validate(item[option.attribute]).map { it.inItem(index) } } +
                    item.keys.map { it.toString() }.filter { it !in known }.map {
                        ErrorMessage(ErrorCodes.UNKNOWN_KEY, attribute, "'$it' is not a valid key for '$attribute'")
                    }
            }
        }
    }

    private fun ErrorMessage.inItem(index: Int) =
        ErrorMessage(code, "$attribute[$index].$field", "item ${index + 1} of '$attribute': $message")
}

/**
 * open set of key/value pairs, edited as inline rows, e.g. environment variables. [keyLabel] and
 * [valueLabel] are the column captions shown in the frontend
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
 * key/value control over a predefined key set: each entry's key is picked from [keys] (an entry's key
 * is the key option's `attribute`, its display label the key option's `title` falling back to the raw
 * key) and its value control follows that key's option type; choice keys should use `dropdown`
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

    override fun validateValue(value: Any?): List<ErrorMessage> {
        if (value !is Map<*, *>) {
            return listOf(ErrorMessage(ErrorCodes.INVALID_VALUE, attribute, "'$attribute' must be a json object"))
        }
        val byAttribute = keys.associateBy { it.attribute }
        return value.entries.flatMap { (key, entryValue) ->
            byAttribute[key.toString()]?.validate(entryValue)
                ?: listOf(ErrorMessage(ErrorCodes.UNKNOWN_KEY, attribute, "'$key' is not a valid key for '$attribute'"))
        }
    }
}

/**
 * multi-select over another entity kind: the frontend renders a tag/chip selector whose choices come
 * from the entity source registered under [entity] (e.g. "domains"); its value is the list of selected
 * entity ids. validating them (existence, visibility) is the owning service manager's concern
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
 * a file belonging to the edited service: the frontend uploads the picked file to the artifacts
 * endpoint straight away, which stores it as a new generation, and this option's value is the id of
 * the generation the service should use - so saving the form is what selects one, and an earlier
 * generation can be selected again.
 *
 * [artifactType] names the `ArtifactType` the uploads are filed under. Only meaningful in an
 * editor: an upload needs a service to belong to, and during the create wizard there is none yet
 * (`ServiceManagerRegistry` refuses a manager that declares one in its wizard).
 */
class ArtifactConfigurationOption(
    attribute: String,
    val artifactType: String,
    required: Boolean = false,
    title: String? = null,
    description: String? = null,
    /** hint for the file picker, e.g. `.jar`; not a server-side restriction */
    val accept: String? = null,
    /** uploads above this are refused, by the frontend up front and by the endpoint for real */
    val maxSizeBytes: Long? = null,
) : ConfigurationOption(attribute, required, title, description),
    Typed<String> {
    override val type = "artifact"
}

/**
 * links to other services of the tenant: the frontend renders the linked services as rows and an
 * add dialog that offers the services of [targetTypes], then the variable groups the picked one
 * exports (`GET /services/{id}/link-variables`) as tickboxes. The value is a list of
 * `{ "service": "<id>", "groups": ["<group id>", ...] }`, one entry per linked service - checked
 * for shape here, and for what it names (a service of the tenant, a group it offers) by the
 * owning service manager, which is the one that can look them up.
 */
class ServiceLinkConfigurationOption(
    attribute: String,
    /** the service types that may be linked; the picker offers nothing else */
    val targetTypes: List<String>,
    required: Boolean = false,
    title: String? = null,
    description: String? = null,
) : ConfigurationOption(attribute, required, title, description),
    Typed<List<Map<String, Any?>>> {
    override val type = "servicelink"

    override fun validateValue(value: Any?): List<ErrorMessage> {
        if (value !is List<*>) {
            return listOf(ErrorMessage(ErrorCodes.INVALID_VALUE, attribute, "'$attribute' must be a json array"))
        }
        return value.flatMapIndexed { index, item ->
            val field = "$attribute[$index]"
            if (item !is Map<*, *>) {
                return@flatMapIndexed listOf(ErrorMessage(ErrorCodes.INVALID_VALUE, field, "link ${index + 1} must be a json object"))
            }
            buildList {
                val service = item[SERVICE] as? String
                if (service.isNullOrBlank() || runCatching { UUID.fromString(service) }.isFailure) {
                    add(ErrorMessage(ErrorCodes.INVALID_VALUE, "$field.$SERVICE", "link ${index + 1} must name a service"))
                }
                val groups = item[GROUPS]
                if (groups !is List<*> || groups.any { it !is String || it.isBlank() }) {
                    add(ErrorMessage(ErrorCodes.INVALID_VALUE, "$field.$GROUPS", "link ${index + 1} must list its variable groups"))
                }
                item.keys.map { it.toString() }.filter { it != SERVICE && it != GROUPS }.forEach {
                    add(ErrorMessage(ErrorCodes.UNKNOWN_KEY, field, "'$it' is not a valid key for a link"))
                }
            }
        }
    }

    companion object {
        /** Keys of one link entry. */
        const val SERVICE = "service"
        const val GROUPS = "groups"
    }
}

/**
 * marker option with no built-in implementation: the frontend renders it with a custom control
 * registered under [type], a free-form discriminator outside the built-in option types. the produced
 * value is whatever that control writes.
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
    /** one line under the type's name in the wizard's type chooser; omitted when null */
    val description: String? = null,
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
