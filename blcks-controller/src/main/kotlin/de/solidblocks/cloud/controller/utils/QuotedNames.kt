package de.solidblocks.cloud.controller.utils

fun quotedNames(names: List<String>): String = names.joinToString(", ") { "'$it'" }
