"""Manages the users of the cluster, with the API and in a browser."""

import json

from playwright.sync_api import Browser, Error, expect

from cluster import ADMIN_TOKEN, Cluster, Node, eventually
from test_email_login import enter_code, request_code
from web_app import Setup, expect_logged_in

PATH = "/v1/users/accounts"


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
    assert add(nodes[2], "ada")[0] == 422

    def check(*expected: str) -> None:
        for node in nodes:
            assert emails(node) == list(expected), node.service

    eventually(lambda: check("ada@example.org", "zoe@example.org"))
    nodes[2].kill()
    nodes[2].start()
    eventually(lambda: check("ada@example.org", "zoe@example.org"))

    for node in nodes:
        assert "example.org" not in node.request("GET", "/v1/health")[1]
        key = f"modules%2Fusers%2Fdefault%2Faccounts%2F{ada['id']}"
        assert node.request("GET", f"/v1/cluster/kv/{key}")[0] == 400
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
        "/v1/session"
    }
    assert status("/v1/session", token) == 200
    for path in ("/v1/health", "/v1/settings", PATH, "/v1/cluster/kv/a", "/v1/users/health"):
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
    # A session is only known to the node that created it.
    assert status(f"{other}/v1/session", token) == 401

    sign_out = f"{other}{PATH}/{account['id']}/sign-out"
    assert status(sign_out, ADMIN_TOKEN, "POST") == 204
    eventually(lambda: _assert_equal(status("/v1/session", token), 401))
    assert _users(setup) == [account]


def _users(setup: Setup) -> list[dict]:
    users = setup.get(setup.url + PATH, Authorization=f"Bearer {ADMIN_TOKEN}")
    assert users
    return users


def _assert_equal(first: object, second: object) -> None:
    assert first == second
