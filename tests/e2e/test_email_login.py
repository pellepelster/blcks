"""Logs in to the web app in a browser, with the code of an email that a real mail server received.

The node and the mail server use the network of the host, because the API can only be reached from the
same machine.
"""

import json
import re
import socket
import urllib.parse
import urllib.request
from collections.abc import Iterator
from pathlib import Path

import pytest
from playwright.sync_api import APIResponse, Browser, Error, Page, Route, expect, sync_playwright

from cluster import ADMIN_TOKEN, SECRET, eventually, run
from openapi import assert_described

MAILPIT = "docker.io/axllent/mailpit:v1.35.1"
ADMIN = "admin@example.org"
MAIL_USER, MAIL_PASSWORD = "blcks", "mail-password"
CODE = re.compile(r"^[0-9A-Z]{4}-[0-9A-Z]{4}$", re.MULTILINE)


def free_ports(count: int) -> list[int]:
    sockets = [socket.create_server(("127.0.0.1", 0)) for _ in range(count)]
    ports = [server.getsockname()[1] for server in sockets]
    for server in sockets:
        server.close()
    return ports


class Setup:
    """A node with the web app, and a mail server."""

    def __init__(self, directory: Path):
        self.directory = directory
        self.containers: dict[str, str] = {}
        self.cluster, self.api, self.smtp, self.mailpit = free_ports(4)
        self.url = f"http://localhost:{self.api}"
        #: What a browser found, e.g. content that was blocked. Checked at the end of each test.
        self.problems: list[str] = []

    def start(self, encryption: str = "none", *mailpit_options: str) -> None:
        smtp = {"host": "localhost", "port": self.smtp, "encryption": encryption}
        smtp |= {"username": MAIL_USER, "password": MAIL_PASSWORD, "from": "blcks@example.org"}
        config = {
            "cluster_secret": SECRET,
            "admin_token": ADMIN_TOKEN,
            "email_login": {"addresses": [ADMIN], "smtp": smtp},
        }
        file = self.directory / "blcks.yaml"
        file.touch(mode=0o600)
        # JSON is also YAML.
        file.write_text(json.dumps(config))
        self._run(
            "mailpit",
            ["--env", f"MP_SMTP_AUTH={MAIL_USER}:{MAIL_PASSWORD}"],
            [MAILPIT, "--listen", f"127.0.0.1:{self.mailpit}", "--smtp", f"127.0.0.1:{self.smtp}"],
            ["--disable-version-check", *(mailpit_options or ["--smtp-auth-allow-insecure"])],
        )
        eventually(lambda: self.mails())
        self._run(
            "node",
            ["--entrypoint", "blcks", "--volume", f"{file}:/run/blcks.yaml:ro"],
            ["localhost/blcks-e2e", "--config", "/run/blcks.yaml", "--controller-id", "node"],
            ["--controller-data-dir", "/data", "--cluster-bootstrap"],
            ["--cluster-listen", f"127.0.0.1:{self.cluster}"],
            ["--api", f"127.0.0.1:{self.api}", "--ui"],
        )
        eventually(lambda: self.health())

    def _run(self, name: str, *arguments: list[str]) -> None:
        options = ["--detach", "--network", "host", "--volume", f"{self.directory}:/shared:ro"]
        flat = [argument for part in arguments for argument in part]
        self.containers[name] = run("podman", "run", *options, *flat).stdout.strip()

    def stop_mail_server(self) -> None:
        run("podman", "kill", self.containers["mailpit"])

    def remove(self) -> None:
        if self.containers:
            run("podman", "rm", "--force", "--volumes", *self.containers.values())

    def logs(self) -> str:
        """The output of the node."""
        result = run("podman", "logs", self.containers["node"], check=False)
        return result.stdout + result.stderr

    def get(self, url: str, **headers: str) -> dict:
        try:
            with urllib.request.urlopen(urllib.request.Request(url, headers=headers)) as response:
                return json.loads(response.read())
        except OSError as error:
            raise AssertionError(f"{url} does not answer") from error

    def health(self) -> dict:
        """The health of the login by email."""
        path = "/v1/login/email/health"
        health = self.get(self.url + path, Authorization=f"Bearer {ADMIN_TOKEN}")
        assert_described("GET", path, 200, json.dumps(health))
        return health

    def mails(self) -> list[dict]:
        return self.get(f"http://127.0.0.1:{self.mailpit}/api/v1/messages")["messages"]

    def code(self) -> str:
        """Waits for the only email, deletes it, and returns its code."""

        def find() -> dict:
            mails = self.mails()
            assert len(mails) == 1, mails
            return mails[0]

        mail = eventually(find)
        assert [to["Address"] for to in mail["To"]] == [ADMIN]
        assert mail["From"]["Address"] == "blcks@example.org"
        assert mail["Subject"] == "Your code for solidblocks"
        base = f"http://127.0.0.1:{self.mailpit}/api/v1"
        text = self.get(f"{base}/message/{mail['ID']}")["Text"].replace("\r", "")
        urllib.request.urlopen(urllib.request.Request(f"{base}/messages", method="DELETE")).close()
        [code] = CODE.findall(text)
        return code

    def open(self, browser: Browser) -> Page:
        """Opens the web app in a new browser, which knows nothing about others."""
        context = browser.new_context(base_url=self.url)
        context.route("**/v1/**", self._check)
        page = context.new_page()
        page.on("pageerror", lambda error: self.problems.append(str(error)))
        page.on("console", self._add_message)
        page.goto("/")
        return page

    def _add_message(self, message) -> None:
        # Rejected logins and a node without a leader are errors for the browser.
        if message.type == "error" and "Failed to load resource" not in message.text:
            self.problems.append(message.text)

    def _check(self, route: Route) -> None:
        """Compares all that the browser gets with the description of the API."""
        try:
            response = route.fetch()
            self._compare(route.request.method, route.request.url, response)
            route.fulfill(response=response)
        except Error:
            # The page was closed or loaded again.
            pass

    def _compare(self, method: str, url: str, response: APIResponse) -> None:
        path = urllib.parse.urlsplit(url).path
        try:
            assert_described(method, path, response.status, response.text())
        except AssertionError as error:
            self.problems.append(str(error))


@pytest.fixture
def setup(tmp_path: Path) -> Iterator[Setup]:
    setup = Setup(tmp_path)
    try:
        yield setup
        assert setup.problems == []
        logs = setup.logs()
        assert ADMIN not in logs and MAIL_PASSWORD not in logs, logs
    finally:
        setup.remove()


@pytest.fixture(scope="session")
def browser() -> Iterator[Browser]:
    with sync_playwright() as playwright:
        browser = playwright.chromium.launch()
        yield browser
        browser.close()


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


def expect_logged_in(page: Page) -> None:
    expect(page.get_by_role("heading", name="Status")).to_be_visible()
    # Only visible with an accepted token.
    expect(page.get_by_text("this node")).to_be_visible()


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
    expect(page.get_by_text("/v1/cluster/status", exact=True)).to_be_visible()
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
    assert setup.health()["status"] == "healthy"
    setup.stop_mail_server()
    page = setup.open(browser)
    request_code(page, ADMIN)

    def is_degraded() -> None:
        health = setup.health()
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
        details = setup.health()["details"]
        assert "its certificate is not trusted" in (details["error"] or "")

    eventually(is_degraded)
    assert setup.mails() == []
