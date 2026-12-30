"""Logs in to the web app in a browser, with the code of an email that a real mail server received."""

import json
import re
import urllib.error
import urllib.request

from playwright.sync_api import Browser, Page, expect

from cluster import ADMIN_TOKEN, eventually, run
from openapi import OPENAPI, assert_described, error_codes, error_fields
from web_app import ADMIN, MAIL_PASSWORD, Setup, expect_logged_in


def request_code(page: Page, address: str) -> None:
    login = page.get_by_role("button", name="email")
    if login.get_attribute("aria-pressed") == "false":
        login.click()
    page.get_by_label("Email address").fill(address)
    page.get_by_role("button", name="Log in").click()
    expect(page.get_by_text("If this address can log in")).to_be_visible()


def enter_code(page: Page, code: str) -> None:
    page.get_by_label("Code").fill(code)
    page.get_by_role("button", name="Log in").click()


def expect_rejected(page: Page) -> None:
    expect(page.get_by_role("alert")).to_contain_text("not correct")


def test_logs_in_with_the_code_of_an_email(setup: Setup, browser: Browser) -> None:
    setup.start()
    page = setup.open(browser)
    request_code(page, " Admin@Example.org ")
    code = setup.code()
    enter_code(page, code.lower().replace("-", " "))
    expect_logged_in(page)
    expect(page).to_have_url(f"{setup.url}/console/status")
    page.reload()
    expect_logged_in(page)
    # To the description of the API, and back.
    page.get_by_role("link", name="API", exact=True).click()
    expect(page.get_by_text("/v1/cluster/admin/status", exact=True)).to_be_visible()
    page.get_by_role("link", name="solidblocks").click()
    expect_logged_in(page)
    page.goto("/console")
    expect_logged_in(page)

    page.get_by_role("button", name="Log out").click()
    expect(page.get_by_role("button", name="email")).to_be_visible()
    assert page.evaluate("sessionStorage.length") == 0


def test_a_code_only_works_once_and_in_its_own_browser(setup: Setup, browser: Browser) -> None:
    setup.start()
    page, other = setup.open(browser), setup.open(browser)
    request_code(page, ADMIN)
    code = setup.code()
    request_code(other, ADMIN)
    other_code = setup.code()
    enter_code(other, code)
    expect_rejected(other)
    enter_code(page, code)
    expect_logged_in(page)

    # The same login again, as somebody would who saw all of it.
    answers = []
    other.on("request", lambda request: answers.append(request.post_data_json))
    enter_code(other, other_code)
    expect_logged_in(other)
    [answer] = [answer for answer in answers if answer]
    path = "/v1/login/email/complete"
    assert other.context.request.post(path, data=answer).status == 401


def test_unknown_addresses_get_no_email(setup: Setup, browser: Browser) -> None:
    setup.start()
    page = setup.open(browser)
    request_code(page, "somebody@example.org")
    unknown = page.locator("form").inner_text()
    enter_code(page, "0000-0000")
    expect_rejected(page)

    page.get_by_role("button", name="Start again").click()
    request_code(page, ADMIN)
    assert page.locator("form").inner_text() == unknown
    # The emails are sent in order, so there would be two if the first one was sent.
    setup.code()


def test_a_code_can_not_be_found_by_trying(setup: Setup, browser: Browser) -> None:
    setup.start()
    page = setup.open(browser)
    for wrong, accepted in ((5, False), (1, True)):
        request_code(page, ADMIN)
        code = setup.code()
        for attempt in range(wrong):
            with page.expect_response("**/complete") as response:
                enter_code(page, f"0000-000{attempt}")
            assert response.value.status == 401
        enter_code(page, code)
        if accepted:
            expect_logged_in(page)
        else:
            expect_rejected(page)
            page.get_by_role("button", name="Start again").click()


def test_other_logins_work_without_the_mail_server(setup: Setup, browser: Browser) -> None:
    setup.start()
    assert setup.health("mail")["status"] == "healthy"
    setup.stop_mail_server()
    page = setup.open(browser)
    request_code(page, ADMIN)

    def is_degraded() -> None:
        health = setup.health("mail")
        assert health["status"] == "degraded"
        assert health["details"] == {"error": "the mail server can not be reached"}

    eventually(is_degraded)
    page.get_by_role("button", name="admin token").click()
    page.get_by_label("Admin token").fill(ADMIN_TOKEN)
    page.get_by_role("button", name="Log in").click()
    expect_logged_in(page)


def test_sends_nothing_to_a_server_with_an_untrusted_certificate(
    setup: Setup, browser: Browser
) -> None:
    key, certificate = setup.directory / "key.pem", setup.directory / "certificate.pem"
    command = ["openssl", "req", "-x509", "-newkey", "ec", "-pkeyopt", "ec_paramgen_curve:P-256"]
    command += ["-nodes", "-days", "1", "-subj", "/CN=localhost"]
    command += ["-addext", "subjectAltName=DNS:localhost", "-addext", "basicConstraints=critical,CA:FALSE"]
    command += ["-keyout", key, "-out", certificate]
    run(*command)
    options = ["--smtp-tls-cert", "/shared/certificate.pem", "--smtp-tls-key", "/shared/key.pem"]
    setup.start("starttls", *options, "--smtp-require-starttls")
    page = setup.open(browser)
    request_code(page, ADMIN)

    def is_degraded() -> None:
        details = setup.health("mail")["details"]
        assert "its certificate is not trusted" in (details["error"] or "")

    eventually(is_degraded)
    assert setup.mails() == []


def test_everything_but_the_login_needs_a_token(setup: Setup) -> None:
    # With everything that a node can have.
    setup.start(grocery=True)

    def status(method: str, path: str, headers: dict[str, str]) -> int:
        request = urllib.request.Request(setup.url + path, method=method, headers=headers)
        try:
            with urllib.request.urlopen(request) as response:
                status, content = response.status, response.read()
        except urllib.error.HTTPError as error:
            status, content = error.code, error.read()
        assert_described(method, path, status, content.decode())
        return status

    without_token = set()
    for template, methods in OPENAPI["paths"].items():
        path = re.sub(r"\{\w+\}", "1", template)
        for method in map(str.upper, methods):
            wrong = {"Authorization": "Bearer wrong"}
            if {status(method, path, headers) for headers in ({}, wrong)} != {401}:
                without_token.add(f"{method} {template}")
    # Only what is needed to log in.
    assert without_token == {
        "GET /v1/logins",
        "POST /v1/logins/app",
        "POST /v1/login/admin-token/begin",
        "POST /v1/login/admin-token/complete",
        "POST /v1/login/email/begin",
        "POST /v1/login/email/complete",
    }


def test_module_8_the_login_is_only_offered_while_it_is_on(setup: Setup, browser: Browser) -> None:
    setup.start()
    page = setup.open(browser)
    request_code(page, ADMIN)
    enter_code(page, setup.code())
    expect_logged_in(page)
    token = {"Authorization": f"Bearer {ADMIN_TOKEN}"}
    settings = f"{setup.url}/v1/mail/admin/configuration"
    assert MAIL_PASSWORD not in json.dumps(setup.get(settings, **token))
    assert setup.get(settings, **token)["secrets"] == {"password": True}

    assert setup.change_settings("login/email", {"enabled": False})[0] == 200

    def logins() -> list[str]:
        return [login["id"] for login in setup.get(f"{setup.url}/v1/logins")]

    def is_off() -> None:
        assert logins() == ["admin-token"]

    eventually(is_off)
    page.reload()
    expect(page.get_by_text("The session has ended, log in again.")).to_be_visible()
    expect(page.get_by_label("Admin token")).to_be_visible()

    # The rest of the settings is still there.
    assert setup.change_settings("login/email", {"enabled": True})[0] == 200

    def is_on() -> None:
        assert logins() == ["admin-token", "email"]

    eventually(is_on)
    assert MAIL_PASSWORD not in setup.logs()


def test_module_8_the_login_needs_the_mail_server(setup: Setup, browser: Browser) -> None:
    setup.start()
    page = setup.open(browser)
    request_code(page, ADMIN)
    enter_code(page, setup.code())
    expect_logged_in(page)

    # Another server does not get the password.
    status, answer = setup.change_settings("mail", {"host": "127.0.0.1"})
    assert (status, error_fields(answer)) == (400, ["password"]), answer
    status, answer = setup.change_settings("mail", {"host": "127.0.0.1", "enabled": False})
    assert status == 200 and json.loads(answer)["secrets"] == {"password": False}, answer

    def is_degraded() -> None:
        health = setup.health()
        assert health["status"] == "degraded"
        assert health["details"] == {"error": "the mail server is turned off"}

    eventually(is_degraded)
    # The session stays, but nobody can log in by email.
    page.reload()
    expect_logged_in(page)
    for address in [ADMIN, "somebody@example.org"]:
        answer = page.context.request.post("/v1/login/email/complete", data={"address": address})
        assert answer.status == 503
    assert setup.mails() == []

    assert setup.change_settings("login/email", {"enabled": False})[0] == 200
    eventually(lambda: expect_off(setup))
    status, answer = setup.change_settings("login/email", {"enabled": True})
    assert (status, error_codes(answer)) == (409, ["email.mail_server_off"]), answer


def expect_off(setup: Setup) -> None:
    assert not setup.health()["enabled"]
