package de.solidblocks.cloud.model

import de.solidblocks.base.EncryptedSecret
import de.solidblocks.base.SolidblocksBaseConfiguration.Companion.INSECURE_DEFAULT_SECRET_KEY
import de.solidblocks.cloud.model.ModelConstants.newResourceId

fun randomName(prefix: String = "a") = "$prefix-" + newResourceId()

fun encryptedWithDefaultKey(plainText: String) = EncryptedSecret.encrypt(INSECURE_DEFAULT_SECRET_KEY, 1, plainText)
