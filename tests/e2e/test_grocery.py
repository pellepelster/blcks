"""Uses the grocery lists with the API, as users who log in by email."""

import base64
import http.client
import json
import threading
from collections.abc import Iterator
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

from cluster import ADMIN_TOKEN, eventually
from openapi import assert_described
from web_app import ADMIN, Setup

#: Has 2 x 2 red pixels.
PHOTO = base64.b64decode(
    "iVBORw0KGgoAAAANSUhEUgAAAAIAAAACCAIAAAD91JpzAAAAEElEQVR4nGP4z8AARAwQCgAf7gP9i18U"
    "1AAAAABJRU5ErkJggg=="
)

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

    def upload(self, photo: bytes) -> int:
        """Returns the ID of the photo."""
        connection = self._send("POST", "/v1/grocery/files", photo, "en")
        response = connection.getresponse()
        content = response.read().decode()
        connection.close()
        assert_described("POST", "/v1/grocery/files", response.status, content)
        assert response.status == 201, content
        return json.loads(content)["id"]

    def photo(self, path: str) -> tuple[int, str, bytes]:
        """The status, the type and the content."""
        connection = self._send("GET", f"/v1/grocery/{path}", None, "en")
        response = connection.getresponse()
        answer = response.status, response.headers.get_content_type(), response.read()
        connection.close()
        return answer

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
        if isinstance(body, bytes):
            content = body
            headers["Content-Type"] = "application/octet-stream"
        elif body is not None:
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
        status, account = admin.request("POST", "/v1/users/admin/accounts", user)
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


def test_security_1_an_app_session_ends_when_the_user_is_signed_out(setup: Setup) -> None:
    setup.start(grocery=True)
    user = add_user(setup, ANNA)
    admin = Client(setup, ADMIN_TOKEN)
    apps = []
    for address in (ANNA, ADMIN):
        status, session = log_in(setup, address).request("POST", "/v1/session/app")
        assert (status, session["expires_in_seconds"]) == (200, None)
        apps.append(Client(setup, session["token"]))
    for app in (*apps, admin):
        assert app.request("POST", "/v1/session/app")[0] == 403

    setup.restart()
    for app in apps:
        status, session = eventually(lambda app=app: accepted(app))
        assert session["role"] == "user"
        assert app.request("GET", "/v1/users/admin/accounts")[0] == 403
        app.grocery("GET", "lists")

    def sign_out() -> None:
        # There is no leader at first.
        assert admin.request("POST", f"/v1/users/admin/accounts/{user}/sign-out")[0] == 204

    eventually(sign_out)
    assert [app.request("GET", "/v1/session")[0] for app in apps] == [401, 200]


def accepted(client: Client) -> tuple[int, dict]:
    status, session = client.request("GET", "/v1/session")
    assert status == 200, session
    return status, session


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

    # Sessions and lists survive a restart.
    setup.restart()
    assert ben.items(food, "?checked=true") == ["Milk"]

    seen_by_ben = ben.changes()
    anna.grocery("PUT", f"lists/{food}", {"name": "Food", "shared": False})
    assert next(seen_by_ben) == food
    ben.grocery("GET", f"lists/{food}", expected=404)
    ben.grocery("GET", f"items/{milk['id']}", expected=404)

    # MODULE-9: nothing is sent anymore to a user who can not log in.
    assert admin.request("DELETE", f"/v1/users/admin/accounts/{ben_id}")[0] == 204
    assert list(seen_by_ben) == []

    # MODULE-8
    seen_by_anna = anna.changes()
    assert setup.change_settings("grocery", {"enabled": False})[0] == 200
    assert list(seen_by_anna) == []
    status, answer = anna.request("GET", "/v1/grocery/lists")
    assert (status, answer["errors"][0]["code"]) == (409, "api.module_off"), answer
    assert setup.change_settings("grocery", {"enabled": True})[0] == 200
    assert anna.items(food, "?checked=true") == ["Milk"]

    # MODULE-4
    health = json.dumps(admin.request("GET", "/v1/grocery/admin/health")[1])
    for private in ("Milk", "Food", ANNA):
        assert private not in health
        assert private not in setup.logs()


class OpenRouter:
    """Takes the place of OpenRouter, so that nothing is sent to it."""

    def __init__(self) -> None:
        self.photos: list[bytes] = []
        photos = self.photos

        class Handler(BaseHTTPRequestHandler):
            def do_GET(self) -> None:
                self._answer({"data": {}})

            def do_POST(self) -> None:
                size = int(self.headers["Content-Length"])
                [message] = json.loads(self.rfile.read(size))["messages"]
                url = message["content"][1]["image_url"]["url"]
                photos.append(base64.b64decode(url.partition(",")[2]))
                eggs = [{"name": "Ei", "quantity": 1, "unit": None}]
                eggs.append({"name": "Eier", "quantity": 2, "unit": None})
                salt = {"name": "Salz", "quantity": None, "unit": None}
                found = json.dumps({"ingredients": [*eggs, salt]})
                self._answer({"choices": [{"message": {"content": found}}]})

            def _answer(self, answer: dict) -> None:
                content = json.dumps(answer).encode()
                self.send_response(200)
                self.send_header("Content-Length", str(len(content)))
                self.end_headers()
                self.wfile.write(content)

            def log_message(self, *_: object) -> None:
                pass

        self._server = ThreadingHTTPServer(("127.0.0.1", 0), Handler)
        self.url = f"http://127.0.0.1:{self._server.server_port}"
        threading.Thread(target=self._server.serve_forever, daemon=True).start()

    def stop(self) -> None:
        self._server.shutdown()
        self._server.server_close()


def test_grocery_7_photos_stay_and_show_items(setup: Setup) -> None:
    openrouter = OpenRouter()
    try:
        setup.start(grocery=True, openrouter_url=openrouter.url)
        add_user(setup, ANNA)
        add_user(setup, BEN)
        anna, ben = log_in(setup, ANNA), log_in(setup, BEN)
        food = anna.grocery("POST", "lists", {"name": "Food", "shared": True}, 201)["id"]
        milk = anna.grocery("POST", "items", {"listId": food, "name": "Milk"}, 201)["id"]
        photo = anna.upload(PHOTO)
        path = f"items/{milk}/photo/{photo}"
        assert ben.photo(path)[0] == 404
        anna.grocery("PUT", f"items/{milk}/photo", {"fileId": photo})
        assert ben.photo(path) == (200, "image/png", PHOTO)
        assert ben.photo(f"{path}?size=128")[0] == 200

        # Nothing is sent before it is set up.
        features = {"discoverItems": False, "aiConfigured": False}
        assert anna.grocery("GET", "features") == features
        anna.grocery("POST", f"files/{photo}/discover/items", expected=409)
        settings = {"enabled": True, "api-key": "not-a-real-key"}
        assert setup.change_settings("openrouter", settings)[0] == 200
        # Each user turns it on for themselves.
        features = {"discoverItems": False, "aiConfigured": True}
        assert anna.grocery("GET", "features") == features
        anna.grocery("POST", f"files/{photo}/discover/items", expected=409)
        anna.grocery("PUT", "settings", {"values": {"ai": True}})
        assert anna.grocery("GET", "features")["discoverItems"]
        assert ben.grocery("GET", "features") == features
        assert openrouter.photos == []
        found = anna.grocery("POST", f"files/{photo}/discover/items")
        assert found == {"items": [{"name": "Eier", "amount": 3}, {"name": "Salz"}]}
        assert openrouter.photos == [PHOTO]
        assert anna.items(food) == ["Milk"]
        ben.grocery("POST", f"files/{photo}/discover/items", expected=404)

        setup.restart()
        ben = log_in(setup, BEN)
        assert ben.photo(path) == (200, "image/png", PHOTO)
        ben.grocery("DELETE", f"items/{milk}/photo", expected=204)
        assert ben.photo(path)[0] == 404
        assert "Eier" not in setup.logs()
    finally:
        openrouter.stop()
