package de.solidblocks.cloud.controller.service

import de.solidblocks.base.ErrorCodes
import de.solidblocks.base.ErrorMessage

fun serviceTypeNotAvailable() =
    ErrorMessage(ErrorCodes.SERVICE_TYPE_NOT_AVAILABLE, "type", "selected service not available for new accounts")
