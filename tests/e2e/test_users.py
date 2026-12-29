"""Manages the users of the cluster, with the API and in a browser."""

import json

from playwright.sync_api import Browser, expect

from cluster import ADMIN_TOKEN, Cluster, Node, eventually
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
