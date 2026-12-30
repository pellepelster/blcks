"""A node whose web app can be opened in a browser, and a real mail server.

The node and the mail server use the network of the host, because the API can only be reached from the
same machine.
"""

import json
import re
import socket
import urllib.error
import urllib.parse
import urllib.request
from collections.abc import Sequence
from pathlib import Path

from playwright.sync_api import APIResponse, Browser, Error, Page, Route, expect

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
        self.parameters: list[str] = []
        self.cluster, self.api, self.smtp, self.mailpit = free_ports(4)
        self.url = f"http://localhost:{self.api}"
        #: What a browser found, e.g. content that was blocked. Checked at the end of each test.
        self.problems: list[str] = []

    def start(
        self,
        encryption: str = "none",
        *mailpit_options: str,
        grocery: bool = False,
        openrouter_url: str | None = None,
        parameters: Sequence[str] = (),
    ) -> None:
        """`parameters` are only for this node."""
        self.parameters = ["--grocery"] if grocery else []
        if openrouter_url:
            self.parameters += ["--openrouter-url", openrouter_url]
        self._run(
            "mailpit",
            ["--env", f"MP_SMTP_AUTH={MAIL_USER}:{MAIL_PASSWORD}"],
            [MAILPIT, "--listen", f"127.0.0.1:{self.mailpit}", "--smtp", f"127.0.0.1:{self.smtp}"],
            ["--disable-version-check", *(mailpit_options or ["--smtp-auth-allow-insecure"])],
        )
        eventually(lambda: self.mails())
        self._start_node("node", self.cluster, self.api, "--cluster-bootstrap", *parameters)
        eventually(lambda: self.health())
        settings = {"host": "localhost", "port": str(self.smtp), "from": "blcks@example.org"}
        settings |= {"encryption": encryption, "username": MAIL_USER, "password": MAIL_PASSWORD}
        self.turn_on("mail", settings)
        self.turn_on("login/email", {"addresses": ADMIN})

    def turn_on(self, module: str, settings: dict[str, bool | str]) -> None:
        status, answer = self.change_settings(module, settings | {"enabled": True})
        assert status == 200, answer

        def is_on() -> None:
            # A node possibly does not know its own change at once.
            assert self.health(module)["enabled"]

        eventually(is_on)

    def start_other_node(self, *parameters: str) -> str:
        """Adds a node to the cluster, and returns the URL of its API."""
        cluster, api = free_ports(2)
        peer = f"127.0.0.1:{self.cluster}"
        self._start_node("other", cluster, api, "--cluster-peer", peer, *parameters)
        return f"http://localhost:{api}"

    def _start_node(self, name: str, cluster: int, api: int, *parameters: str) -> None:
        file = self.directory / f"{name}.yaml"
        file.touch(mode=0o600)
        # JSON is also YAML.
        file.write_text(json.dumps({"cluster_secret": SECRET, "admin_token": ADMIN_TOKEN}))
        self._run(
            name,
            ["--entrypoint", "blcks", "--volume", f"{file}:/run/blcks.yaml:ro"],
            ["localhost/blcks-e2e", "--config", "/run/blcks.yaml", "--controller-id", name],
            ["--controller-data-dir", "/data", "--cluster-listen", f"127.0.0.1:{cluster}"],
            ["--api", f"127.0.0.1:{api}", "--ui", *self.parameters, *parameters],
        )

    def _run(self, name: str, *arguments: list[str]) -> None:
        options = ["--detach", "--network", "host", "--volume", f"{self.directory}:/shared:ro"]
        flat = [argument for part in arguments for argument in part]
        self.containers[name] = run("podman", "run", *options, *flat).stdout.strip()

    def restart(self) -> None:
        """Kills the node, so that it can not write anything before it ends."""
        run("podman", "kill", self.containers["node"])
        run("podman", "start", self.containers["node"])
        eventually(lambda: self.health())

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

    def health(self, module: str = "login/email") -> dict:
        path = f"/v1/{module}/admin/health"
        health = self.get(self.url + path, Authorization=f"Bearer {ADMIN_TOKEN}")
        assert_described("GET", path, 200, json.dumps(health))
        return health

    def change_settings(self, module: str, values: dict[str, bool | str]) -> tuple[int, str]:
        path = f"/v1/{module}/admin/configuration"
        headers = {"Authorization": f"Bearer {ADMIN_TOKEN}", "Content-Type": "application/json"}
        content = json.dumps({"values": values}).encode()
        request = urllib.request.Request(self.url + path, content, headers, method="PUT")

        def send() -> tuple[int, str]:
            try:
                with urllib.request.urlopen(request) as response:
                    return response.status, response.read().decode()
            except urllib.error.HTTPError as error:
                # There is no leader at first.
                assert error.code != 503
                return error.code, error.read().decode()

        status, answer = eventually(send)
        assert_described("PUT", path, status, answer)
        return status, answer

    def mails(self) -> list[dict]:
        return self.get(f"http://127.0.0.1:{self.mailpit}/api/v1/messages")["messages"]

    def code(self, address: str = ADMIN) -> str:
        """Waits for the only email, deletes it, and returns its code."""

        def find() -> dict:
            mails = self.mails()
            assert len(mails) == 1, mails
            return mails[0]

        mail = eventually(find)
        assert [to["Address"] for to in mail["To"]] == [address]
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


def expect_logged_in(page: Page) -> None:
    expect(page.get_by_role("heading", name="Status")).to_be_visible()
    # Only visible with an accepted token.
    expect(page.get_by_text("this node")).to_be_visible()
