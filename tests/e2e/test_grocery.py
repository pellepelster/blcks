"""Uses the grocery lists with the API, as users who log in by email."""

import http.client
import json
from collections.abc import Iterator

from cluster import ADMIN_TOKEN, eventually
from openapi import assert_described
from web_app import Setup

ANNA, BEN = "anna@example.org", "ben@example.org"


class Client:
    """Somebody who is logged in."""

    def __init__(self, setup: Setup, token: str):
        self.setup = setup
        self.token = token

    def request(
        self, method: str, path: str, body: object = None, language: str = "en"
    ) -> tuple[int, object]:
        connection = self._send(method, path, body, language)
        response = connection.getresponse()
        content = response.read().decode()
        connection.close()
        assert_described(method, path.partition("?")[0], response.status, content)
        is_json = response.headers.get_content_type() == "application/json"
        return response.status, json.loads(content) if is_json else content

    def grocery(self, method: str, path: str, body: object = None, expected: int = 200) -> dict:
        status, content = self.request(method, f"/v1/grocery/{path}", body)
        assert status == expected, content
        return content

    def items(self, list_id: int, query: str = "") -> list[str]:
        page = self.grocery("GET", f"lists/{list_id}/items{query}")
        return [item["name"] for item in page["items"]]

    def changes(self) -> Iterator[int]:
        """The IDs of the lists that change. Ends when the node closes the connection."""
        connection = self._send("GET", "/v1/grocery/changes", None, "en")
        response = connection.getresponse()
        assert response.status == 200
        assert response.readline() == b": listening\n"

        def read() -> Iterator[int]:
            for line in response:
                if line.startswith(b"data: "):
                    yield json.loads(line.removeprefix(b"data: "))["listId"]
            connection.close()

        return read()

    def _send(
        self, method: str, path: str, body: object, language: str
    ) -> http.client.HTTPConnection:
        headers = {"Authorization": f"Bearer {self.token}", "Accept-Language": language}
        content = None
        if body is not None:
            content = json.dumps(body)
            headers["Content-Type"] = "application/json"
        connection = http.client.HTTPConnection("127.0.0.1", self.setup.api, timeout=20)
        connection.request(method, path, content, headers)
        return connection


def add_user(setup: Setup, address: str) -> str:
    """Returns the ID of the user."""
    admin = Client(setup, ADMIN_TOKEN)
    user = {"email": address, "name": ""}

    def add() -> dict:
        # There is no leader at first.
        status, account = admin.request("POST", "/v1/users/accounts", user)
        assert status == 201, account
        return account

    return eventually(add)["id"]


def log_in(setup: Setup, address: str) -> Client:
    client = Client(setup, "")
    _, step = client.request("POST", "/v1/login/email/complete", {"address": address})
    code = {"code": setup.code(address), "state": step["state"]}
    status, token = client.request("POST", "/v1/login/email/complete", code)
    assert status == 200, token
    return Client(setup, token["token"])


def test_list_2_users_share_a_grocery_list(setup: Setup) -> None:
    setup.start(grocery=True)
    add_user(setup, ANNA)
    ben_id = add_user(setup, BEN)
    anna, ben = log_in(setup, ANNA), log_in(setup, BEN)
    admin = Client(setup, ADMIN_TOKEN)

    [own] = anna.grocery("GET", "lists")["items"]
    status, german = ben.request("GET", "/v1/grocery/lists", language="de")
    assert (status, german["items"][0]["name"]) == (200, "Meine Einkäufe")
    anna.grocery("POST", "items", {"listId": own["id"], "name": "Gift"}, 201)
    for client in (ben, admin):
        client.grocery("GET", f"lists/{own['id']}", expected=404)

    food = anna.grocery("POST", "lists", {"name": "Food", "shared": True}, 201)["id"]
    seen_by_anna, seen_by_ben = anna.changes(), ben.changes()
    milk = {"listId": food, "name": "Milk", "amount": 2, "unit": "l"}
    milk = ben.grocery("POST", "items", milk, 201)
    assert next(seen_by_anna) == food and next(seen_by_ben) == food
    assert anna.items(food) == ["Milk"]
    anna.grocery("POST", f"items/{milk['id']}/check")
    assert next(seen_by_ben) == food
    assert ben.items(food) == []
    assert ben.items(food, "?checked=true") == ["Milk"]
    [suggestion] = ben.grocery("GET", f"lists/{food}/suggestions?text=mi")["items"]
    assert suggestion["name"] == "Milk"
    ben.grocery("PUT", f"lists/{food}", {"name": "Food", "shared": False}, 403)

    # Sessions end with the node, the lists do not.
    setup.restart()
    assert anna.request("GET", "/v1/grocery/lists")[0] == 401
    anna, ben = log_in(setup, ANNA), log_in(setup, BEN)
    assert ben.items(food, "?checked=true") == ["Milk"]

    seen_by_ben = ben.changes()
    anna.grocery("PUT", f"lists/{food}", {"name": "Food", "shared": False})
    assert next(seen_by_ben) == food
    ben.grocery("GET", f"lists/{food}", expected=404)
    ben.grocery("GET", f"items/{milk['id']}", expected=404)

    # MODULE-9: nothing is sent anymore to a user who can not log in.
    assert admin.request("DELETE", f"/v1/users/accounts/{ben_id}")[0] == 204
    assert list(seen_by_ben) == []

    # MODULE-8
    seen_by_anna = anna.changes()
    assert setup.change_settings("grocery", {"enabled": False})[0] == 200
    assert list(seen_by_anna) == []
    assert anna.request("GET", "/v1/grocery/lists") == (409, "Grocery is turned off")
    assert setup.change_settings("grocery", {"enabled": True})[0] == 200
    assert anna.items(food, "?checked=true") == ["Milk"]

    # MODULE-4
    health = json.dumps(admin.request("GET", "/v1/grocery/health")[1])
    for private in ("Milk", "Food", ANNA):
        assert private not in health
        assert private not in setup.logs()
