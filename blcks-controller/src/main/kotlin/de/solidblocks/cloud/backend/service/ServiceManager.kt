package de.solidblocks.cloud.backend.service

import de.solidblocks.base.ErrorMessage
import de.solidblocks.cloud.backend.service.model.ServiceFrontendConfiguration
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.services.ServiceEntity

interface ServiceManager {
    /** Identifies the service type this manager handles (e.g. `docker`, `postgresql`). */
    val type: String

    fun frontendConfiguration(): ServiceFrontendConfiguration

    fun validateOnCreate(
        name: String,
        configuration: Map<String, Any>,
    ): List<ErrorMessage> = emptyList()

    fun validateOnUpdate(
        existing: ServiceEntity,
        configuration: Map<String, Any>,
    ): List<ErrorMessage> = emptyList()

    /**
     * Called after a service of this type was created, within the creating transaction —
     * a failing hook rolls the creation back. [permissions] are the creating caller's.
     */
    fun afterCreate(
        service: ServiceEntity,
        configuration: Map<String, Any>,
        permissions: ResourcePermissions,
    ) {}

    /**
     * Called after a service of this type was updated, within the updating transaction —
     * a failing hook rolls the update back. [permissions] are the updating caller's.
     */
    fun afterUpdate(
        service: ServiceEntity,
        configuration: Map<String, Any>,
        permissions: ResourcePermissions,
    ) {}

    fun validateStep(
        stepId: String,
        attributes: Map<String, Any>,
    ): List<ErrorMessage> = emptyList()

    /**
     * The configuration handed out for [service]: managers can overlay attributes whose
     * truth lives outside the stored configuration json (e.g. connections kept on the
     * other entity's side), so editor reads always reflect the current state.
     */
    fun configuration(
        service: ServiceEntity,
        configuration: Map<String, Any>,
        permissions: ResourcePermissions,
    ): Map<String, Any> = configuration
}
