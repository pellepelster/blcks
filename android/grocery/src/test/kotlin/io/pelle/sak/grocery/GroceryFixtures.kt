package io.pelle.sak.grocery

import io.pelle.sak.api.blcks.GroceryCategoryResponse
import io.pelle.sak.api.blcks.GroceryDiscoveredItemResponse
import io.pelle.sak.api.blcks.GroceryDiscoveredResponse
import io.pelle.sak.api.blcks.GroceryItemResponse
import io.pelle.sak.api.blcks.GroceryListResponse
import io.pelle.sak.api.blcks.GrocerySettingsResponse
import io.pelle.sak.api.blcks.GrocerySuggestionResponse
import io.pelle.sak.grocery.api.GroceryApi
import io.pelle.sak.testing.FakeBackend
import io.pelle.sak.testing.json

// what the fake backend answers for the grocery app, of the generated classes of the api (testing,
// Fixtures.kt), for the tests of the model, the rotations and the screenshots

const val CREATED = "2026-10-30T08:00:00.000Z"

// the grocery api of the fake backend, what the model makes for a url and a session
fun FakeBackend.api(
    url: String,
    token: String?,
    languages: String? = null,
) = GroceryApi(client, url, token, languages)

fun list(
    id: Int,
    name: String,
    shared: Boolean = false,
    mine: Boolean = true,
    icon: String? = null,
    items: Int = 0,
) = json(GroceryListResponse(id = id, name = name, shared = shared, mine = mine, items = items, createdAt = CREATED, icon = icon, updatedAt = null))

// an item to buy, bought with checkedAt
fun item(
    id: Int,
    listId: Int,
    name: String,
    categoryId: Int? = null,
    amount: Double? = null,
    unit: String? = null,
    photoId: Int? = null,
    checkedAt: String? = null,
) = json(
    GroceryItemResponse(
        id = id,
        listId = listId,
        name = name,
        createdAt = CREATED,
        amount = amount,
        unit = unit,
        categoryId = categoryId,
        updatedAt = null,
        photoId = photoId,
        checkedAt = checkedAt,
    ),
)

fun category(
    id: Int,
    name: String,
    icon: String? = null,
) = json(GroceryCategoryResponse(id = id, name = name, icon = icon))

fun suggestion(
    id: Int,
    name: String,
    amount: Double? = null,
    unit: String? = null,
    categoryId: Int? = null,
) = json(GrocerySuggestionResponse(id = id, name = name, amount = amount, unit = unit, categoryId = categoryId))

// what the backend discovered on a photo
fun discovered(vararg items: GroceryDiscoveredItemResponse) = json(GroceryDiscoveredResponse(items.toList()))

fun found(
    name: String,
    amount: Double? = null,
    unit: String? = null,
) = GroceryDiscoveredItemResponse(name = name, amount = amount, unit = unit)

// aiConfigured: an AI is set up, by default when the user turned it on
fun grocerySettings(
    discoverItems: Boolean,
    aiConfigured: Boolean = discoverItems,
) = json(GrocerySettingsResponse(discoverItems = discoverItems, aiConfigured = aiConfigured))

// what a node answers when nobody is signed in: the login by mail
const val LOGINS = """[{"id":"admin-token","path":"login/admin-token","name":"admin token"},{"id":"email","path":"login/email","name":"email"}]"""

// the settings each user has for themselves (GET /settings), and their values
const val OWN_SETTINGS =
    """[{"id":"grocery","path":"grocery","name":"Grocery","description":"","settings":[""" +
        """{"name":"ai","label":"Use AI","description":"Sends photos to an AI.","type":"switch","default":false},""" +
        """{"name":"other","label":"Other","description":"","type":"text","default":"","max_length":10,"secret":false}]}]"""

fun ownSettings(ai: Boolean) = """{"values":{"ai":$ai,"other":"a"},"secrets":{}}"""
