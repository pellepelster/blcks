package de.solidblocks.utils

data class ProcessResult(
    val exitCode: Int,
    val stdout: String,
    val stderr: String,
)
