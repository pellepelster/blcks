package de.solidblocks.cloud.ansible

import java.nio.file.Path
import kotlin.io.path.absolutePathString

@DslMarker
annotation class AnsibleDsl

class Inventory(
    val groups: List<Group>,
) {
    fun render(): String =
        buildString {
            groups.forEachIndexed { index, group ->
                if (index > 0) appendLine()
                append(group.render())
            }
        }
}

class Group(
    val name: String,
    val hosts: List<Host>,
    val vars: Map<String, String>,
) {
    fun render(): String =
        buildString {
            appendLine("[$name]")
            hosts.forEach { appendLine(it.render()) }
            if (vars.isNotEmpty()) {
                appendLine()
                appendLine("[$name:vars]")
                vars.forEach { (key, value) -> appendLine("$key=$value") }
            }
        }
}

class Host(
    val name: String,
    val vars: Map<String, String>,
) {
    fun render(): String =
        buildString {
            append(name)
            vars.forEach { (key, value) -> append(" $key=$value") }
        }
}

@AnsibleDsl
class VarsScope {
    val vars = linkedMapOf<String, String>()

    infix fun String.to(value: String) {
        vars[this] = value
    }

    // Without this overload a `Path` value silently resolves to the stdlib
    // `kotlin.to`, producing a discarded Pair instead of an inventory var.
    infix fun String.to(value: Path) {
        vars[this] = value.absolutePathString()
    }
}

@AnsibleDsl
class GroupBuilder(
    private val name: String,
) {
    private val hosts = mutableListOf<Host>()
    private val groupVars = linkedMapOf<String, String>()

    fun host(
        name: String,
        block: VarsScope.() -> Unit = {},
    ) {
        hosts += Host(name, VarsScope().apply(block).vars)
    }

    fun vars(block: VarsScope.() -> Unit) {
        groupVars.putAll(VarsScope().apply(block).vars)
    }

    fun build(): Group = Group(name, hosts, groupVars)
}

@AnsibleDsl
class InventoryBuilder {
    private val groups = mutableListOf<Group>()

    fun group(
        name: String,
        block: GroupBuilder.() -> Unit,
    ) {
        groups += GroupBuilder(name).apply(block).build()
    }

    fun build(): Inventory = Inventory(groups)
}

fun inventory(block: InventoryBuilder.() -> Unit): Inventory = InventoryBuilder().apply(block).build()
