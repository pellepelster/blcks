package de.solidblocks.cloud.model.extension

import org.junit.jupiter.api.extension.AfterAllCallback
import org.junit.jupiter.api.extension.BeforeEachCallback
import org.junit.jupiter.api.extension.ExtensionContext
import org.junit.jupiter.api.extension.ParameterContext
import org.junit.jupiter.api.extension.ParameterResolver
import org.springframework.test.context.junit.jupiter.SpringExtension

class ModelTestbedExtension :
    BeforeEachCallback,
    AfterAllCallback,
    ParameterResolver {
    override fun beforeEach(context: ExtensionContext) {
        modelTestbed(context).cleanAllTables()
    }

    override fun supportsParameter(
        parameterContext: ParameterContext,
        extensionContext: ExtensionContext,
    ) = parameterContext.parameter.type == ModelTestbed::class.java

    override fun resolveParameter(
        parameterContext: ParameterContext,
        extensionContext: ExtensionContext,
    ) = modelTestbed(extensionContext)

    private fun modelTestbed(extensionContext: ExtensionContext) = ModelTestbed(SpringExtension.getApplicationContext(extensionContext))

    override fun afterAll(context: ExtensionContext) {
        modelTestbed(context).cleanAllTables()
    }
}
