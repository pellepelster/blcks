package de.solidblocks.cloud.controller.service.model

import com.fasterxml.jackson.annotation.JsonIgnore
import com.fasterxml.jackson.annotation.JsonSubTypes
import com.fasterxml.jackson.annotation.JsonTypeInfo
import de.solidblocks.base.ErrorCodes
import de.solidblocks.base.ErrorMessage
import io.swagger.v3.oas.annotations.media.ArraySchema
import io.swagger.v3.oas.annotations.media.DiscriminatorMapping
import io.swagger.v3.oas.annotations.media.Schema
import java.util.UUID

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
    JsonSubTypes.Type(value = EnvironmentEntityListConfigurationOption::class, name = "environmententitylist"),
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
        DiscriminatorMapping(value = "environmententitylist", schema = EnvironmentEntityListConfigurationOption::class),
        DiscriminatorMapping(value = "artifact", schema = ArtifactConfigurationOption::class),
        DiscriminatorMapping(value = "servicelink", schema = ServiceLinkConfigurationOption::class),
    ],
)
sealed class ConfigurationOption(
    val attribute: String,
    val required: Boolean = false,
    val title: String? = null,
    val description: String? = null,
    val validators: List<Validator>? = null,
    val readonly: Boolean = false,
) {
    abstract val type: String

    /** What a message calls this option: its title, as the reader sees it, or its attribute. */
    @get:JsonIgnore
    val label: String get() = title ?: attribute

    fun validate(value: Any?): List<ErrorMessage> =
        buildList {
            if (value.isEmptyConfigValue()) {
                if (required) add(ErrorMessage(ErrorCodes.REQUIRED, attribute, "'$label' is required"))
                // null is absent, and an absent option is left to `required` alone - only a value
                // that was sent and is empty is one an option can have more to say about
                if (value == null || !validatesEmptyValue) return@buildList
            }
            validators.orEmpty().forEach { it.validate(attribute, value, label)?.let(::add) }
            addAll(validateValue(value))
        }

    /**
     * Whether [validateValue] also sees a value that is present but empty, such as an empty list.
     * Off by default, because empty means unset for most options and [required] covers it. An
     * option with a rule about how many entries it takes turns this on.
     */
    protected open val validatesEmptyValue: Boolean = false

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

interface Typed<out T>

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

fun ServiceFrontendConfigurationEditor.artifactOptions(): List<ArtifactConfigurationOption> =
    sections
        .flatMap { listOf(it) + flattenContainers(it.children) }
        .flatMap { it.options }
        .filterIsInstance<ArtifactConfigurationOption>()

fun ServiceFrontendConfigurationCreateWizard.artifactOptions(): List<ArtifactConfigurationOption> =
    steps
        .flatMap { flattenContainers(it.children) }
        .flatMap { it.options }
        .filterIsInstance<ArtifactConfigurationOption>()

private fun ServiceFrontendConfigurationCreateWizard.pathOf(option: ConfigurationOption): List<String>? =
    steps.firstNotNullOfOrNull { sectionPath(it.attribute, it.children, option) }

private fun ServiceFrontendConfigurationEditor.pathOf(option: ConfigurationOption): List<String>? =
    sections.firstNotNullOfOrNull { section ->
        if (section.options.any { it === option }) {
            listOfNotNull(section.attribute)
        } else {
            sectionPath(section.attribute, section.children, option)
        }
    }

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
            listOf(ErrorMessage(ErrorCodes.INVALID_BOOLEAN, attribute, "'$label' must be a boolean"))
        }
}

data class DropdownChoice(
    val label: String,
    val name: String,
)

@Suppress("ktlint:standard:enum-entry-name-case")
enum class ChoiceDisplay {
    dropdown,
    card,
    multi,
    tag,
}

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
            ErrorMessage(ErrorCodes.INVALID_CHOICE, attribute, "'$it' is not a valid choice for '$label'")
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
 * A repeating group of options: one entry per port, per database, per user.
 *
 * [minItems] and [maxItems] bound how many entries the list takes, and null leaves that end open.
 * Both are served to the console, which stops offering the add dialog at the maximum, but the rule
 * is enforced here, because the api is reachable without the console.
 */
class ListConfigurationOption(
    attribute: String,
    val options: List<SimpleConfigurationOption>,
    required: Boolean = false,
    title: String? = null,
    description: String? = null,
    val summary: String? = null,
    @get:ArraySchema(schema = Schema(ref = "#/components/schemas/ListConfigurationOption"))
    val lists: List<ListConfigurationOption> = emptyList(),
    val minItems: Int? = null,
    val maxItems: Int? = null,
) : ConfigurationOption(attribute, required, title, description),
    Typed<List<Map<String, Any?>>> {
    override val type = "list"

    /** An empty list is what [minItems] exists to refuse, so it has to reach [validateValue]. */
    override val validatesEmptyValue = minItems != null

    override fun validateValue(value: Any?): List<ErrorMessage> {
        if (value !is List<*>) {
            return listOf(ErrorMessage(ErrorCodes.INVALID_VALUE, attribute, "'$label' must be a json array"))
        }
        return itemCount(value) +
            value.flatMapIndexed { index, item ->
                if (item !is Map<*, *>) {
                    listOf(ErrorMessage(ErrorCodes.INVALID_VALUE, attribute, "item ${index + 1} of '$label' must be a json object"))
                } else {
                    val known = (options + lists).map { it.attribute }.toSet()
                    (options + lists).flatMap { option -> option.validate(item[option.attribute]).map { it.inItem(index) } } +
                        item.keys.map { it.toString() }.filter { it !in known }.map {
                            ErrorMessage(ErrorCodes.UNKNOWN_KEY, attribute, "'$it' is not a valid key for '$label'")
                        }
                }
            }
    }

    private fun itemCount(value: List<*>): List<ErrorMessage> =
        buildList {
            if (minItems != null && value.size < minItems) {
                add(ErrorMessage(ErrorCodes.MIN, attribute, "'$label' must hold at least $minItems ${entries(minItems)}"))
            }
            if (maxItems != null && value.size > maxItems) {
                add(ErrorMessage(ErrorCodes.MAX, attribute, "'$label' must hold at most $maxItems ${entries(maxItems)}"))
            }
        }

    private fun entries(count: Int) = if (count == 1) "entry" else "entries"

    private fun ErrorMessage.inItem(index: Int) = ErrorMessage(code, "$attribute[$index].$field", "item ${index + 1} of '$label': $message")
}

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

    /**
     * The shape the editor writes: a json object of string values. The keys are free, so what a
     * key may be is up to the service that declares the option.
     */
    override fun validateValue(value: Any?): List<ErrorMessage> {
        if (value !is Map<*, *>) {
            return listOf(ErrorMessage(ErrorCodes.INVALID_VALUE, attribute, "'$label' must be a json object"))
        }
        return value.entries.mapNotNull { (key, entryValue) ->
            when {
                key !is String || key.isBlank() ->
                    ErrorMessage(ErrorCodes.INVALID_VALUE, attribute, "'$label' has an entry without a key")
                entryValue !is String ->
                    ErrorMessage(ErrorCodes.INVALID_VALUE, attribute, "the value of '$key' in '$label' must be a string")
                else -> null
            }
        }
    }
}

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
            return listOf(ErrorMessage(ErrorCodes.INVALID_VALUE, attribute, "'$label' must be a json object"))
        }
        val byAttribute = keys.associateBy { it.attribute }
        return value.entries.flatMap { (key, entryValue) ->
            byAttribute[key.toString()]?.validate(entryValue)
                ?: listOf(ErrorMessage(ErrorCodes.UNKNOWN_KEY, attribute, "'$key' is not a valid key for '$label'"))
        }
    }
}

class EntityListConfigurationOption(
    attribute: String,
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
 * A multi-select over another entity kind where each pick also names the environment it applies in,
 * such as the pages editor's domains. Like [EntityListConfigurationOption], what is pickable comes
 * from [entity], so any service type gets per-environment assignment by declaring this option.
 *
 * The value is a list of `{entity, environment}` objects, both ids. An entity appears at most once,
 * because assigning one to two environments is what the option prevents.
 */
class EnvironmentEntityListConfigurationOption(
    attribute: String,
    val entity: String,
    required: Boolean = false,
    title: String? = null,
    description: String? = null,
    readonly: Boolean = false,
) : ConfigurationOption(attribute, required, title, description, readonly = readonly),
    Typed<List<Map<String, Any?>>> {
    override val type = "environmententitylist"

    override fun validateValue(value: Any?): List<ErrorMessage> {
        if (value !is List<*>) {
            return listOf(ErrorMessage(ErrorCodes.INVALID_VALUE, attribute, "'$label' must be a json array"))
        }

        val seen = mutableSetOf<String>()

        return value.flatMapIndexed { index, item ->
            val field = "$attribute[$index]"
            if (item !is Map<*, *>) {
                return@flatMapIndexed listOf(ErrorMessage(ErrorCodes.INVALID_VALUE, field, "entry ${index + 1} must be a json object"))
            }
            buildList {
                val entityId = item[ENTITY] as? String
                if (entityId == null || runCatching { UUID.fromString(entityId) }.isFailure) {
                    add(ErrorMessage(ErrorCodes.INVALID_VALUE, "$field.$ENTITY", "entry ${index + 1} must name a $entity entry"))
                } else if (!seen.add(entityId)) {
                    add(ErrorMessage(ErrorCodes.DUPLICATE_VALUE, "$field.$ENTITY", "entry ${index + 1} is listed twice"))
                }

                val environment = item[ENVIRONMENT] as? String
                if (environment == null || runCatching { UUID.fromString(environment) }.isFailure) {
                    add(ErrorMessage(ErrorCodes.INVALID_VALUE, "$field.$ENVIRONMENT", "entry ${index + 1} must name an environment"))
                }

                item.keys.map { it.toString() }.filter { it != ENTITY && it != ENVIRONMENT }.forEach {
                    add(ErrorMessage(ErrorCodes.UNKNOWN_KEY, field, "'$it' is not a valid key for '$label'"))
                }
            }
        }
    }

    companion object {
        const val ENTITY = "entity"
        const val ENVIRONMENT = "environment"
    }
}

class ArtifactConfigurationOption(
    attribute: String,
    val artifactType: String,
    required: Boolean = false,
    title: String? = null,
    description: String? = null,
    val accept: String? = null,
    val maxSizeBytes: Long? = null,
) : ConfigurationOption(attribute, required, title, description),
    Typed<String> {
    override val type = "artifact"
}

class ServiceLinkConfigurationOption(
    attribute: String,
    val targetTypes: List<String>,
    required: Boolean = false,
    title: String? = null,
    description: String? = null,
) : ConfigurationOption(attribute, required, title, description),
    Typed<List<Map<String, Any?>>> {
    override val type = "servicelink"

    override fun validateValue(value: Any?): List<ErrorMessage> {
        if (value !is List<*>) {
            return listOf(ErrorMessage(ErrorCodes.INVALID_VALUE, attribute, "'$label' must be a json array"))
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
        const val SERVICE = "service"
        const val GROUPS = "groups"
    }
}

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
    val title: String? = null,
    val description: String? = null,
    val attribute: String? = null,
    val options: List<ConfigurationOption> = emptyList(),
    @get:ArraySchema(schema = Schema(ref = "#/components/schemas/ConfigurationOptionContainer"))
    val children: List<ConfigurationOptionContainer> = emptyList(),
)

data class ConfigurationWizardStep(
    val id: String,
    val title: String? = null,
    val description: String? = null,
    val attribute: String? = null,
    val children: List<ConfigurationOptionContainer>,
)

data class ServiceFrontendConfigurationCreateWizard(
    val title: String,
    val steps: List<ConfigurationWizardStep>,
    val description: String? = null,
)

data class ServiceFrontendConfigurationEditor(
    val title: String,
    val sections: List<ConfigurationOptionContainer>,
)

/**
 * What the console renders a service type's create wizard and editor from.
 *
 * Every title, description, choice label and key-value column label in it is the English default.
 * The console translates them from its own catalog, keyed by [type], step id, container id, option
 * attribute path (`ports.port` for an item option of the list `ports`) and choice name, and shows
 * the text sent here where the catalog has none. Those ids are therefore part of the contract with
 * the console: a renamed id drops its translations without an error.
 *
 * This type goes over the wire and is not named `<Type>Response`, which is the one exception to the
 * rule in `doc/architecture/CODE.md` that a wire type carries that name. The same rule says a
 * `<Type>Response` is never referenced by a service, and this one has to be: `ServiceManager`
 * declares it, and each service type builds its own. What a service type says of its editor is the
 * wire format itself, so there is no second shape to map it onto - a parallel tree of response
 * types would copy all nine types in this file and change nothing that is sent.
 * [ServiceLinkGroupResponse] and [ServiceMetricsConfigResponse] beside it are built in the
 * controller alone, and carry the name.
 */
data class ServiceFrontendConfiguration(
    val type: String,
    val create: ServiceFrontendConfigurationCreateWizard,
    val editor: ServiceFrontendConfigurationEditor,
)
