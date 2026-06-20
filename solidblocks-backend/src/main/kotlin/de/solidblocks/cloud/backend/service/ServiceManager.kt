package de.solidblocks.cloud.backend.service

import de.solidblocks.cloud.backend.error.ErrorMessage
import de.solidblocks.cloud.backend.service.model.LinkVariable
import de.solidblocks.cloud.backend.service.model.ServiceFrontendConfiguration
import de.solidblocks.cloud.model.services.ServiceEntity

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

    /**
     * The services a service of this type may link to, chosen from [candidates] (all of the
     * tenant's services). Defaults to all candidates; a type can narrow the set.
     */
    fun linkableServices(candidates: List<ServiceEntity>): List<ServiceEntity> = candidates

    /**
     * The variables a service of this type offers to a [consumerType] service that links to it.
     * Defaults to none; a type overrides it to expose e.g. connection variables.
     */
    fun linkVariables(consumerType: String): List<LinkVariable> = emptyList()
}
