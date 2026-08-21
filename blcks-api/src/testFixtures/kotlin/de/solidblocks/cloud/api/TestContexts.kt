package de.solidblocks.cloud.api

import de.solidblocks.cloud.api.log.LogContext
import de.solidblocks.cloud.api.log.TimingLogContext
import de.solidblocks.cloud.api.resources.BaseResource
import de.solidblocks.cloud.api.resources.InfrastructureResourceLookup

object TestLogContext : LogContext {
    override val indent: Int get() = 0

    override fun indent(): LogContext = this

    override fun unindent(): LogContext = this

    override fun withTiming(): TimingLogContext = throw UnsupportedOperationException("the test log context does not record timings")

    override fun info(message: String) = Unit

    override fun warning(message: String) = Unit

    override fun debug(message: String) = Unit

    override fun error(message: String) = Unit

    override fun success(message: String) = Unit

    override fun bold(message: String) = message

    override fun dim(message: String) = message
}

// Nested lookups resolve to "not found"; tests that need real lookups bring their own
// context (see TestApplyContext for a lookup-provider-driven implementation).
object TestLookupContext : ProvisionerLookupContext {
    override fun <RuntimeType, ResourceLookupType : InfrastructureResourceLookup<RuntimeType>> lookup(
        lookup: ResourceLookupType,
    ): RuntimeType? = null
}

object TestDiffContext : ProvisionerDiffContext {
    override fun <RuntimeType, ResourceLookupType : InfrastructureResourceLookup<RuntimeType>> lookup(
        lookup: ResourceLookupType,
    ): RuntimeType? = null

    override val log: LogContext get() = TestLogContext

    override fun hasPendingChange(resource: BaseResource) = false
}

object TestDestroyContext : ProvisionerDestroyContext {
    override fun <RuntimeType, ResourceLookupType : InfrastructureResourceLookup<RuntimeType>> lookup(
        lookup: ResourceLookupType,
    ): RuntimeType? = null

    override val log: LogContext get() = TestLogContext
}
