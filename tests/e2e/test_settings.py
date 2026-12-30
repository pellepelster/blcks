"""Changes the settings of the modules, with the API and in a browser.

The nodes with an enabled OpenRouter have no connection to the internet, so nothing is sent to it.
"""

import json

from playwright.sync_api import Browser, expect

from cluster import ADMIN_TOKEN, Cluster, Node, eventually
from openapi import error_codes
from web_app import Setup, expect_logged_in

PATH = "/v1/openrouter/admin/configuration"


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
    assert (status, error_codes(content)) == (502, ["openrouter.api_key_not_checked"]), content
    check()
    for node in nodes:
        assert node.request("GET", "/v1/cluster/admin/kv/modules%2Fopenrouter%2Fdefault%2Fconfiguration")[0] == 400
        assert "private-key" not in node.request("GET", "/v1/admin/health")[1]
    openrouter = json.loads(nodes[0].request("GET", "/v1/openrouter/admin/health")[1])
    assert (openrouter["enabled"], openrouter["status"]) == (False, "healthy")
    assert "private-key" not in cluster.logs()


def test_module_7_pages_of_modules(setup: Setup, browser: Browser) -> None:
    setup.start()
    page = setup.open(browser)
    page.get_by_label("Admin token").fill(ADMIN_TOKEN)
    page.get_by_role("button", name="Log in").click()
    expect_logged_in(page)

    entries = page.get_by_role("navigation", name="Modules").get_by_role("link")
    names = ["Admin token", "Cluster", "Email", "HTTPS", "Mail server", "Module settings", "Node data", "OpenRouter", "Session authority", "Users"]
    expect(entries.locator(".nav-text")).to_have_text(names)
    tabs = page.get_by_role("navigation", name="Parts of the module").get_by_role("link")
    for name in ["Admin token", "Cluster", "Email", "Node data"]:
        entries.filter(has_text=name).click()
        expect(page.get_by_role("heading", level=1)).to_have_text(name)
        expect(tabs).to_have_text(["Configuration", "Status"] if name == "Email" else ["Status"])
        tabs.filter(has_text="Status").click()
        expect(page.get_by_role("region", name="Status").get_by_text("healthy")).to_have_count(1)
    # The open tab is a part of the address.
    page.goto("/console/modules/cluster?tab=status")
    expect(page.get_by_role("region", name="Status")).to_be_visible()


def test_module_8_page_of_a_module_that_is_off(setup: Setup, browser: Browser) -> None:
    setup.start()
    # A key from before. It is not checked while the module is off.
    status, content = setup.change_settings("openrouter", {"api-key": "private-key"})
    assert status == 200, content
    page = setup.open(browser)
    page.get_by_label("Admin token").fill(ADMIN_TOKEN)
    page.get_by_role("button", name="Log in").click()
    expect_logged_in(page)

    entry = page.get_by_role("navigation", name="Modules").get_by_role("link", name="OpenRouter")
    expect(entry).to_contain_text("off")
    entry.click()
    form = page.get_by_role("form", name="Configuration: OpenRouter")
    switch = form.get_by_role("switch", name="Use OpenRouter")
    key, save = form.get_by_label("API key", exact=True), form.get_by_role("button", name="Save")
    expect(switch).not_to_be_checked()
    expect(form.get_by_text("Configure OpenRouter access to enable AI functions.")).to_be_visible()
    for hidden in (key, save, page.get_by_role("navigation", name="Parts of the module")):
        expect(hidden).to_have_count(0)

    # Not saved with a key, because this node could reach OpenRouter.
    switch.click()
    expect(key).to_have_attribute("placeholder", "Set, but never shown")
    assert "private-key" not in page.content()
    form.get_by_role("button", name="Remove: API key").click()
    save.click()
    expect(form.get_by_role("alert")).to_have_text("An API key is needed to use OpenRouter.")
    switch.click()
    expect(key).to_have_count(0)
    page.reload()
    expect(switch).not_to_be_checked()
    switch.click()
    expect(key).to_have_attribute("placeholder", "Set, but never shown")
    assert "private-key" not in setup.logs()
