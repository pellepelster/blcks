package io.pelle.sak.core.api

import io.ktor.client.HttpClient
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.pelle.sak.api.model.ExchangeResponse
import io.pelle.sak.api.model.LoginRequest
import io.pelle.sak.api.model.UserSettingResponse
import io.pelle.sak.api.model.UserSettingScopeResponse
import io.pelle.sak.api.model.UserSettingsResponse
import io.pelle.sak.core.R
import io.pelle.sak.core.SakModel
import io.pelle.sak.core.uiText
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

// an api where users sign in with a code they get by mail and type into the app. The app shows this
// sign-in and the QR code of the web app (SakModel.codeLogin): no password, no link
interface CodeLogin {
    // sends a code if the address may sign in, the answer is the same for every address: what the
    // code has to be sent with
    suspend fun requestCode(address: String): String

    // the token of a session of this app, which does not expire (SECURITY-1 of blcks)
    suspend fun signInWithCode(
        state: String,
        code: String,
    ): String
}

// the api of a node of blcks, e.g. https://blcks.example.org/v1. An app of blcks has it instead of
// SakApi; the calls of SakApi that blcks does not have are never made
open class BlcksApi(
    client: HttpClient,
    url: String,
    token: String? = null,
    languages: String? = null,
) : SakApi(client, url, token, languages, LoginRequest.Client.WEB),
    CodeLogin {
    override suspend fun apiUrl(allowUrl: Boolean): String = "$url/v1"

    // fails without the login by mail, the only one of the apps
    override suspend fun multiUser(): Boolean {
        val logins: List<Login> = client.get("$url/logins") { session() }.answer(R.string.error_no_sak)
        if (logins.none { it.id == EMAIL }) throw ApiException(0, uiText(R.string.error_no_code_login))
        return true
    }

    // the apps are not updated from a node
    override suspend fun version(): String? = null

    // a user has an address only
    override suspend fun userName(): String? = null

    override suspend fun requestCode(address: String): String =
        complete(mapOf("address" to address), R.string.error_code_not_requested).state
            ?: throw ApiException(0, uiText(R.string.error_code_not_requested))

    override suspend fun signInWithCode(
        state: String,
        code: String,
    ): String {
        val session = complete(mapOf("state" to state, "code" to code), R.string.error_code_wrong).token
        // the session of the login ends soon by itself, nothing keeps its token
        val app: LoginAnswer =
            client
                .post("$url/session/app") { bearerAuth(session ?: throw ApiException(0, uiText(R.string.error_code_wrong))) }
                .answer(R.string.error_code_not_checked)
        return app.token ?: throw ApiException(0, uiText(R.string.error_code_not_checked))
    }

    // the code of the QR code; the session belongs to the user the node names, not the one of the link
    override suspend fun connectExchange(token: String): ExchangeResponse {
        val app: LoginAnswer =
            client
                .post("$url/logins/app") {
                    session()
                    contentType(ContentType.Application.Json)
                    setBody(mapOf("code" to token))
                }.answer(R.string.error_qr_not_used, unauthorized = R.string.error_qr_invalid)
        val session = app.token ?: throw ApiException(0, uiText(R.string.error_qr_not_used))
        val user: User = client.get("$url/session") { bearerAuth(session) }.answer(R.string.error_qr_not_used)
        return ExchangeResponse(session, user.name, SakModel.NEVER.toString(), emptyList(), "/")
    }

    private suspend fun complete(
        values: Map<String, String>,
        unauthorized: Int,
    ): LoginAnswer =
        client
            .post("$url/login/$EMAIL/complete") {
                session()
                contentType(ContentType.Application.Json)
                setBody(values)
            }.answer(R.string.error_code_not_checked, unauthorized)

    // the switches of all modules that have settings for each user
    override suspend fun userSettings(): UserSettingsResponse {
        val modules: List<Module> = client.get("$url/settings") { session() }.answer(R.string.error_settings_not_read)
        return UserSettingsResponse(
            modules.map { module ->
                val values: Values = client.get("$url/${module.path}/settings") { session() }.answer(R.string.error_settings_not_read)
                module.scope(values)
            },
        )
    }

    override suspend fun setUserSettings(
        scope: String,
        values: Map<String, JsonPrimitive>,
    ): UserSettingScopeResponse {
        val modules: List<Module> = client.get("$url/settings") { session() }.answer(R.string.error_settings_not_saved)
        val module = modules.firstOrNull { it.path == scope } ?: throw ApiException(0, uiText(R.string.error_settings_not_saved))
        val saved: Values =
            client
                .put("$url/${module.path}/settings") {
                    session()
                    contentType(ContentType.Application.Json)
                    setBody(JsonObject(mapOf("values" to JsonObject(values))))
                }.answer(R.string.error_settings_not_saved)
        return module.scope(saved)
    }

    @Serializable
    private class Login(
        val id: String,
    )

    // the token of a finished login, or the state of the next step. The spec has a class for each of
    // the two, which the generator can not tell apart; no toString shows the token
    @Serializable
    private class LoginAnswer(
        val token: String? = null,
        val state: String? = null,
    )

    @Serializable
    private class User(
        val name: String,
    )

    @Serializable
    private class Module(
        val path: String,
        val name: String,
        val settings: List<Setting>,
    ) {
        fun scope(values: Values) =
            UserSettingScopeResponse(
                path,
                name,
                settings.filter { it.type == "switch" }.map {
                    val value = values.values[it.name] ?: it.default
                    UserSettingResponse(it.name, it.label, it.description, UserSettingResponse.Type.BOOLEAN, it.default, value, true)
                },
            )
    }

    @Serializable
    private class Setting(
        val name: String,
        val label: String,
        val description: String,
        val type: String,
        val default: JsonPrimitive,
    )

    @Serializable
    private class Values(
        val values: Map<String, JsonPrimitive>,
    )

    private companion object {
        const val EMAIL = "email"
    }
}
