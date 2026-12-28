"""Changes the settings of the modules, with the API and in a browser.

The nodes with an enabled OpenRouter have no connection to the internet, so nothing is sent to it.
"""

import json

from playwright.sync_api import Browser, expect

from cluster import ADMIN_TOKEN, Cluster, Node, eventually
from web_app import Setup, expect_logged_in

PATH = "/v1/openrouter/settings"


def read(node: Node) -> dict:
    status, content = node.request("GET", PATH)
    assert status == 200, content
    return json.loads(content)


def change(node: Node, **values: bool | str) -> tuple[int, str]:
    values = {name.replace("_", "-"): value for name, value in values.items()}
    return node.request("PUT", PATH, json.dumps({"values": values}), "application/json")


def test_settings_are_the_same_on_all_nodes(cluster: Cluster) -> None:
    nodes = cluster.start_healthy("node1", "node2", "node3")
    before = read(nodes[0])
    assert before["secrets"] == {"api-key": False}
    assert before["values"]["enabled"] is False

    status, content = change(nodes[1], api_key="private-key", vision_model="a/b")
    assert status == 200, content
    expected = {
        "values": before["values"] | {"vision-model": "a/b"},
        "secrets": {"api-key": True},
    }
    assert json.loads(content) == expected

    def check() -> None:
        for node in nodes:
            assert read(node) == expected, node.service

    eventually(check)
    nodes[2].kill()
    nodes[2].start()
    eventually(check)

    # The key can not be checked without a connection to the internet.
    status, content = change(nodes[0], enabled=True)
    assert status == 422
    assert content == "API key: it could not be checked, because OpenRouter can not be reached."
    check()
    for node in nodes:
        assert node.request("GET", "/v1/cluster/kv/settings%2Fopenrouter")[0] == 400
        assert "private-key" not in node.request("GET", "/v1/health")[1]
    assert "private-key" not in cluster.logs()


def test_module_13_pages_of_modules(setup: Setup, browser: Browser) -> None:
    setup.start()
    page = setup.open(browser)
    page.get_by_label("Admin token").fill(ADMIN_TOKEN)
    page.get_by_role("button", name="Log in").click()
    expect_logged_in(page)

    entries = page.get_by_role("navigation", name="Modules").get_by_role("link")
    expect(entries).to_have_text(["Admin token", "Cluster", "Email", "Node data", "OpenRouter"])
    for entry in entries.all():
        entry.click()
        expect(page.get_by_role("heading", level=1)).to_have_text(entry.inner_text())
        tabs = page.get_by_role("navigation", name="Parts of the module").get_by_role("link")
        expect(tabs.last).to_have_text("Status")
        tabs.last.click()
        expect(page.get_by_role("region", name="Status").get_by_text("healthy")).to_have_count(1)
    # The open tab is a part of the address.
    page.reload()
    expect(page.get_by_role("region", name="Status")).to_be_visible()
    expect(tabs).to_have_text(["Settings", "Status"])
    tabs.first.click()
    form = page.get_by_role("form", name="Settings: OpenRouter")
    key, model = form.get_by_label("API key", exact=True), form.get_by_label("Model for images")
    expect(form.get_by_role("switch", name="Use OpenRouter")).not_to_be_checked()
    expect(key).to_have_attribute("placeholder", "Not set")
    # Never turned on, because this node could reach OpenRouter.
    key.fill("private-key")
    model.fill("a/b")
    form.get_by_role("button", name="Save").click()
    expect(form.get_by_text("Saved")).to_be_visible()
    expect(key).to_have_value("")

    page.reload()
    expect(model).to_have_value("a/b")
    expect(key).to_have_attribute("placeholder", "Set, but never shown")
    assert "private-key" not in page.content()
    form.get_by_role("button", name="Remove: API key").click()
    form.get_by_role("button", name="Save").click()
    expect(key).to_have_attribute("placeholder", "Not set")
    expect(form.get_by_role("button", name="Remove: API key")).to_have_count(0)
    assert "private-key" not in setup.logs()
