package de.solidblocks.cloud.controller.service

import de.solidblocks.base.ErrorCodes
import de.solidblocks.base.ErrorMessage

/**
 * The refusal of a type that is offered in the wizard but takes no new services yet. It names the
 * `type` field, which no wizard step renders, so the console shows it as a general error.
 */
fun serviceTypeNotAvailable() =
    ErrorMessage(ErrorCodes.SERVICE_TYPE_NOT_AVAILABLE, "type", "selected service not available for new accounts")
