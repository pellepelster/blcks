package de.solidblocks.cloud.controller.services.phpfpm.model

/**
 * What a php-fpm service is made of, and both parts are set on create only: the name, and the PHP
 * version (`8.3`, `8.4` or `8.5`). A null version takes the newest one.
 */
data class CreatePhpFpmRequest(
    val name: String,
    val version: String?,
)
