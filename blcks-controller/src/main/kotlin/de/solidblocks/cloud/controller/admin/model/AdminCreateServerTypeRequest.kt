package de.solidblocks.cloud.controller.admin.model

data class AdminCreateServerTypeRequest(
    val name: String,
    val provider: String,
    val cpus: Int,
    val memory: Long,
    val diskSize: Long,
    val diskType: String,
)
