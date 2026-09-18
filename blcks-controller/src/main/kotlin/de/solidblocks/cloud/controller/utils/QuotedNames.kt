package de.solidblocks.cloud.controller.utils

/**
 * Names for a message a person reads, each in single quotes: `'a', 'b'`. A refusal names what is
 * in the way with it, so the reader knows what to act on first.
 */
fun quotedNames(names: List<String>): String = names.joinToString(", ") { "'$it'" }
