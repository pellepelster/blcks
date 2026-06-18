package de.solidblocks.backend.service

import de.solidblocks.backend.error.ErrorMessage
import de.solidblocks.backend.service.model.ServiceFrontendConfiguration
import de.solidblocks.model.services.ServiceEntity

interface ServiceManager {
    /** Identifies the service type this manager handles (e.g. `docker`, `postgresql`). */
    val type: String

    fun frontendConfiguration(): ServiceFrontendConfiguration

    /**
     * Validates the configuration of a service that is about to be created. Returns the collected
     * validation errors; an empty list means the service is created. Defaults to no validation.
     */
    fun validateOnCreate(
        name: String,
        configuration: Map<String, Any>,
    ): List<ErrorMessage> = emptyList()

    /**
     * Validates the configuration of an [existing] service that is about to be updated. Returns the
     * collected validation errors; an empty list means the service is updated. Defaults to no
     * validation.
     */
    fun validateOnUpdate(
        existing: ServiceEntity,
        name: String,
        configuration: Map<String, Any>,
    ): List<ErrorMessage> = emptyList()

    /**
     * Validates the [attributes] of a single create-wizard step (identified by [stepId]) when the
     * user moves forward. Returns the collected validation errors; an empty list lets the step
     * change proceed. Defaults to no validation.
     */
    fun validateStep(
        stepId: String,
        attributes: Map<String, Any>,
    ): List<ErrorMessage> = emptyList()
}
