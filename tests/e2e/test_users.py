"""Manages the users of the cluster, with the API and in a browser."""

import json
import urllib.request

from playwright.sync_api import Browser, Error, expect

from cluster import ADMIN_TOKEN, Cluster, Node, eventually
from test_email_login import enter_code, request_code
from web_app import ADMIN, Setup, expect_logged_in

PATH = "/v1/users/admin/accounts"


def emails(node: Node) -> list[str]:
    status, content = node.request("GET", PATH)
    assert status == 200, content
    return [user["email"] for user in json.loads(content)]


def add(node: Node, email: str) -> tuple[int, str]:
    user = json.dumps({"email": email, "name": "Private name"})
    return node.request("POST", PATH, user, "application/json")


def test_users_are_the_same_on_all_nodes(cluster: Cluster) -> None:
    nodes = cluster.start_healthy("node1", "node2", "node3")
    status, content = add(nodes[0], "Ada@example.org")
    assert status == 201, content
    ada = json.loads(content)
    assert add(nodes[1], "zoe@example.org")[0] == 201
    # Also if this node does not know the user yet.
    assert add(nodes[2], "ada@example.org")[0] == 409
    assert add(nodes[2], "ada")[0] == 400

    def check(*expected: str) -> None:
        for node in nodes:
            assert emails(node) == list(expected), node.service

    eventually(lambda: check("ada@example.org", "zoe@example.org"))
    nodes[2].kill()
    nodes[2].start()
    eventually(lambda: check("ada@example.org", "zoe@example.org"))

    for node in nodes:
        assert "example.org" not in node.request("GET", "/v1/admin/health")[1]
        key = f"modules%2Fusers%2Fdefault%2Faccounts%2F{ada['id']}"
        assert node.request("GET", f"/v1/cluster/admin/kv/{key}")[0] == 400
    sign_out = f"{PATH}/{ada['id']}/sign-out"
    assert nodes[1].request("POST", sign_out)[0] == 204
    assert nodes[1].request("POST", f"{PATH}/unknown/sign-out")[0] == 404
    assert "sessions" not in nodes[1].request("GET", PATH)[1]
    assert nodes[1].request("DELETE", f"{PATH}/{ada['id']}")[0] == 204
    eventually(lambda: check("zoe@example.org"))
    logs = cluster.logs().lower()
    assert "example.org" not in logs and "private name" not in logs


def test_users_in_the_console(setup: Setup, browser: Browser) -> None:
    setup.start()
    page = setup.open(browser)
    page.get_by_label("Admin token").fill(ADMIN_TOKEN)
    page.get_by_role("button", name="Log in").click()
    expect_logged_in(page)
    page.get_by_role("navigation", name="Modules").get_by_role("link", name="Users").click()
    expect(page.get_by_text("There are no users yet.")).to_be_visible()

    form = page.get_by_role("form", name="Add a user")
    rows = page.get_by_role("table", name="Users").locator("tbody tr")
    for email, name in [("zoe@example.org", ""), ("Ada@example.org", "Ada")]:
        form.get_by_label("Email address").fill(email)
        form.get_by_label("Name").fill(name)
        form.get_by_role("button", name="Add").click()
        expect(rows.filter(has_text=email.lower())).to_have_count(1)
    expect(rows.locator("td:first-child")).to_have_text(["ada@example.org", "zoe@example.org"])
    form.get_by_label("Email address").fill("ada@example.org")
    form.get_by_role("button", name="Add").click()
    message = "There already is a user with this email address."
    expect(page.get_by_role("alert")).to_have_text(message)

    page.get_by_role("button", name="Delete: ada@example.org").click()
    page.get_by_role("button", name="Delete now: ada@example.org").click()
    expect(rows.locator("td:first-child")).to_have_text(["zoe@example.org"])
    page.reload()
    expect(rows.locator("td:first-child")).to_have_text(["zoe@example.org"])


def test_module_9_a_user_logs_in_by_email(setup: Setup, browser: Browser) -> None:
    setup.start()
    user = "ada@example.org"
    admin = setup.open(browser)
    admin.get_by_label("Admin token").fill(ADMIN_TOKEN)
    admin.get_by_role("button", name="Log in").click()
    expect_logged_in(admin)
    admin.get_by_role("navigation", name="Modules").get_by_role("link", name="Users").click()
    form = admin.get_by_role("form", name="Add a user")
    form.get_by_label("Email address").fill(user)
    form.get_by_role("button", name="Add").click()
    delete = admin.get_by_role("button", name=f"Delete: {user}")
    expect(delete).to_be_visible()

    page = setup.open(browser)
    paths = []
    page.on("request", lambda request: paths.append(request.url.removeprefix(setup.url)))

    def log_in() -> str:
        request_code(page, user)
        enter_code(page, setup.code(user))
        expect(page.get_by_text(f"You are logged in as {user}.")).to_be_visible()
        return page.evaluate("Object.values(sessionStorage)[0]")

    def status(path: str, token: str, method: str = "GET") -> int:
        headers = {"Authorization": f"Bearer {token}"}
        return page.context.request.fetch(path, method=method, headers=headers).status

    token = log_in()
    page.goto("/console/modules/cluster")
    expect(page.get_by_text(f"You are logged in as {user}.")).to_be_visible()
    expect(page.get_by_role("navigation")).to_have_count(0)
    # The page does not even ask for what is only for administrators.
    assert {path for path in paths if path.startswith("/v1/") and "log" not in path} == {
        "/v1/session",
        "/v1/settings",
    }
    assert status("/v1/session", token) == 200
    for path in ("/v1/admin/health", "/v1/admin/configuration", PATH, "/v1/cluster/admin/kv/a", "/v1/users/admin/health", "/v1/openrouter/admin/configuration"):
        assert status(path, token) == 403, path

    page.get_by_role("button", name="Log out").click()
    expect(page.get_by_role("button", name="email")).to_be_visible()
    eventually(lambda: _assert_equal(status("/v1/session", token), 401))

    token = log_in()
    admin.get_by_role("button", name=f"Sign out: {user}").click()
    expect(admin.get_by_role("status")).to_have_text(f"{user} is signed out.")
    assert status("/v1/session", token) == 401
    page.reload()
    expect(page.get_by_text("The session has ended, log in again.")).to_be_visible()

    token = log_in()
    delete.click()
    admin.get_by_role("button", name=f"Delete now: {user}").click()
    expect(admin.get_by_text("There are no users yet.")).to_be_visible()
    assert status("/v1/session", token) == 401
    assert user not in setup.logs()


def test_settings_2_each_user_has_own_settings_on_all_nodes(setup: Setup, browser: Browser) -> None:
    setup.start(grocery=True)
    other = setup.start_other_node()
    ada, zoe = "ada@example.org", "zoe@example.org"
    eventually(lambda: _add_user(setup, ada))
    eventually(lambda: _add_user(setup, zoe))
    path = "/v1/grocery/settings"

    def log_in(user: str) -> tuple[Page, str]:
        page = setup.open(browser)
        request_code(page, user)
        enter_code(page, setup.code(user))
        expect(page.get_by_text(f"You are logged in as {user}.")).to_be_visible()
        return page, page.evaluate("Object.values(sessionStorage)[0]")

    def has_ai(page: Page, url: str, token: str) -> bool:
        headers = {"Authorization": f"Bearer {token}"}
        response = page.context.request.get(url + path, headers=headers)
        assert response.status == 200
        return response.json()["values"]["ai"]

    (page, token), (other_page, other_token) = log_in(ada), log_in(zoe)
    switch = page.get_by_role("switch", name="Find the items in my photos with AI")
    expect(switch).not_to_be_checked()
    switch.check()
    page.get_by_role("button", name="Save").click()
    expect(page.get_by_text("Saved", exact=True)).to_be_visible()
    page.reload()
    expect(switch).to_be_checked()
    eventually(lambda: _assert_equal(has_ai(page, other, token), True))
    assert not has_ai(other_page, setup.url, other_token)
    other_page.reload()
    expect(other_page.get_by_role("switch")).not_to_be_checked()

    # Somebody who is added again starts with the defaults.
    [account] = [user for user in _users(setup) if user["email"] == ada]
    admin = {"Authorization": f"Bearer {ADMIN_TOKEN}"}
    deleted = page.context.request.delete(f"{PATH}/{account['id']}", headers=admin)
    assert deleted.status == 204
    _add_user(setup, ada)
    page, token = log_in(ada)
    assert not has_ai(page, setup.url, token)


def test_the_session_authority_shows_its_public_key(setup: Setup, browser: Browser) -> None:
    setup.start()
    page = setup.open(browser)
    page.get_by_label("Admin token").fill(ADMIN_TOKEN)
    page.get_by_role("button", name="Log in").click()
    expect_logged_in(page)
    # The admin token has no settings of its own.
    expect(page.get_by_role("link", name="My settings")).to_have_count(0)
    modules = page.get_by_role("navigation", name="Modules")
    modules.get_by_role("link", name="Session authority").click()
    status = page.get_by_role("region", name="Status")
    expect(status.get_by_text("public key fingerprint")).to_be_visible()
    expect(status.get_by_text("SHA256:")).to_be_visible()
    expect(status.get_by_text("derived from the secret of the cluster")).to_be_visible()


def test_a_sign_out_ends_the_sessions_on_all_nodes(setup: Setup, browser: Browser) -> None:
    setup.start()
    other = setup.start_other_node()
    user = "ada@example.org"
    page = setup.open(browser)

    def status(url: str, token: str, method: str = "GET", **options) -> int:
        headers = {"Authorization": f"Bearer {token}"}
        try:
            return page.context.request.fetch(url, method=method, headers=headers, **options).status
        except Error:
            # The other node has not started yet.
            return 0

    new = {"email": user, "name": ""}

    def add_user() -> None:
        assert status(other + PATH, ADMIN_TOKEN, "POST", data=new) == 201

    eventually(add_user)
    [account] = eventually(lambda: _users(setup))
    request_code(page, user)
    enter_code(page, setup.code(user))
    expect(page.get_by_text(f"You are logged in as {user}.")).to_be_visible()
    token = page.evaluate("Object.values(sessionStorage)[0]")
    assert status("/v1/session", token) == 200
    # All nodes accept it, also after a restart.
    eventually(lambda: _assert_equal(status(f"{other}/v1/session", token), 200))

    sign_out = f"{other}{PATH}/{account['id']}/sign-out"
    assert status(sign_out, ADMIN_TOKEN, "POST") == 204
    eventually(lambda: _assert_equal(status("/v1/session", token), 401))
    assert _users(setup) == [account]


def test_sessions_and_their_end_survive_a_restart(setup: Setup, browser: Browser) -> None:
    setup.start()
    page = setup.open(browser)

    def status(token: str, method: str = "GET") -> int:
        headers = {"Authorization": f"Bearer {token}"}
        try:
            return page.context.request.fetch("/v1/session", method=method, headers=headers).status
        except Error:
            # The node has not started yet.
            return 0

    # Without a leader, it is not known yet whether other nodes accept an ended session.
    eventually(lambda: _add_user(setup, "zoe@example.org"))
    tokens = []
    for _ in range(2):
        request_code(page, ADMIN)
        enter_code(page, setup.code(ADMIN))
        expect_logged_in(page)
        tokens.append(page.evaluate("Object.values(sessionStorage)[0]"))
        page.evaluate("sessionStorage.clear()")
        page.goto("/console/")
    ended, kept = tokens
    assert status(ended, "DELETE") == 204
    assert (status(ended), status(kept)) == (401, 200)
    setup.restart()
    eventually(lambda: _assert_equal(status(kept), 200))
    assert status(ended) == 401


def _add_user(setup: Setup, email: str) -> None:
    request = urllib.request.Request(
        setup.url + PATH,
        json.dumps({"email": email, "name": ""}).encode(),
        {"Authorization": f"Bearer {ADMIN_TOKEN}", "Content-Type": "application/json"},
    )
    try:
        urllib.request.urlopen(request).close()
    except OSError as error:
        raise AssertionError("the user was not added") from error


def _users(setup: Setup) -> list[dict]:
    users = setup.get(setup.url + PATH, Authorization=f"Bearer {ADMIN_TOKEN}")
    assert users
    return users


def _assert_equal(first: object, second: object) -> None:
    assert first == second
