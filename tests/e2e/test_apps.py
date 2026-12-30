"""Connects an app in the web app for the users. The tests of the web app read its QR code."""

import json
import os
import re
import time
import urllib.error
import urllib.request
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

from playwright.sync_api import Browser, expect

from cluster import ADMIN_TOKEN, eventually
from test_email_login import enter_code, request_code
from test_grocery import ANNA, Client, add_user
from web_app import Setup

CODE = "/v1/session/app/code"


def test_security_1_a_user_connects_an_app(setup: Setup, browser: Browser) -> None:
    setup.start(grocery=True)
    add_user(setup, ANNA)
    page = setup.open(browser)
    page.set_viewport_size({"width": 390, "height": 844})
    page.goto("/apps")
    request_code(page, ANNA)
    enter_code(page, setup.code(ANNA))
    expect(page.get_by_role("heading", name="Connect an app")).to_be_visible()
    expect(page.locator("strong", has_text=ANNA)).to_be_visible()
    with page.expect_response(lambda response: response.url.endswith(CODE)) as created:
        page.get_by_role("button", name="Show the code").click()
    expect(page.get_by_role("img", name="QR code")).to_be_visible()
    if directory := os.environ.get("BLCKS_SCREENSHOTS"):
        page.screenshot(path=Path(directory) / "apps.png", full_page=True)

    phone = Client(setup, "")
    login = {"code": created.value.json()["code"]}
    status, session = phone.request("POST", "/v1/logins/app", login)
    assert (status, session["expires_in_seconds"]) == (200, None)
    expect(page.get_by_text("The app is connected.")).to_be_visible()
    assert phone.request("POST", "/v1/logins/app", login)[0] == 401
    # The logout of the browser does not end the session of the app.
    page.get_by_role("button", name="Log out").click()
    expect(page.get_by_role("button", name="email")).to_be_visible()
    app = Client(setup, session["token"])
    app.grocery("GET", "lists")
    assert app.request("POST", CODE)[0] == 403
    assert login["code"] not in setup.logs() and session["token"] not in setup.logs()


def test_security_1_a_code_works_once_on_all_nodes(setup: Setup, browser: Browser) -> None:
    setup.start(grocery=True)
    other = setup.start_other_node()
    eventually(lambda: add_user(setup, ANNA))
    page = setup.open(browser)
    page.goto("/apps/")
    request_code(page, ANNA)
    enter_code(page, setup.code(ANNA))

    def new_code() -> dict[str, str]:
        with page.expect_response(lambda response: response.url.endswith(CODE)) as created:
            page.get_by_role("button", name=re.compile("Show (the|a new) code")).click()
        return {"code": created.value.json()["code"]}

    def log_in(url: str, login: dict[str, str]) -> tuple[int, str]:
        response = page.context.request.post(url + "/v1/logins/app", data=login)
        return response.status, response.text()

    def log_in_at_other_node(login: dict[str, str]) -> str:
        # It possibly does not know the code yet.
        status, answer = log_in(other, login)
        assert status == 200
        return json.loads(answer)["token"]

    login = new_code()
    token = eventually(lambda: log_in_at_other_node(login))
    # The node that created the code knows that it was used.
    expect(page.get_by_text("The app is connected.")).to_be_visible()
    assert log_in(setup.url, login)[0] == log_in(other, login)[0] == 401
    Client(setup, token).grocery("GET", "lists")
    # Both at the same time.
    login = new_code()
    time.sleep(1)
    with ThreadPoolExecutor() as executor:
        attempts = [executor.submit(_log_in, url, login) for url in (setup.url, other)]
    assert sorted(attempt.result() for attempt in attempts) == [200, 401]


def _log_in(url: str, login: dict[str, str]) -> int:
    headers = {"Content-Type": "application/json"}
    data = json.dumps(login).encode()
    request = urllib.request.Request(url + "/v1/logins/app", data, headers)
    try:
        with urllib.request.urlopen(request) as response:
            return response.status
    except urllib.error.HTTPError as error:
        return error.code


def test_security_1_the_code_ends_with_the_session_of_the_user(setup: Setup, browser: Browser) -> None:
    setup.start(grocery=True)
    user = add_user(setup, ANNA)
    page = setup.open(browser)
    page.goto("/apps/connect")
    request_code(page, ANNA)
    enter_code(page, setup.code(ANNA))
    with page.expect_response(lambda response: response.url.endswith(CODE)) as created:
        page.get_by_role("button", name="Show the code").click()
    admin = Client(setup, ADMIN_TOKEN)
    assert admin.request("POST", f"/v1/users/admin/accounts/{user}/sign-out")[0] == 204
    login = {"code": created.value.json()["code"]}
    assert Client(setup, "").request("POST", "/v1/logins/app", login)[0] == 401
    # The page notices it when it asks whether the code was used.
    expect(page.get_by_text("The session has ended")).to_be_visible()
