"""HTTPS with certificates of Pebble, the test server of Let's Encrypt."""

import http.client
import json
import re
import socket
import ssl
import urllib.request

from playwright.sync_api import Browser, expect

from cluster import ADMIN_TOKEN, eventually, run
from web_app import Setup, expect_logged_in, free_ports

PEBBLE = "ghcr.io/letsencrypt/pebble@sha256:b436c398c723ca209129218e907a3c3fdcaeab71bc42e5bdef819645ad94ac37"
#: Always leads to the own machine, also in the browser.
DOMAIN = "blcks.localhost"
SETTINGS = {"domain": DOMAIN, "email": "", "accept-terms": True, "test-server": False}


class Https:
    def __init__(self, setup: Setup):
        self.setup = setup
        self.acme, self.management, self.http, self.https = free_ports(4)
        self.root = setup.directory / "root.pem"
        # The server for the certificates has a certificate itself.
        container = run("podman", "create", PEBBLE).stdout.strip()
        run("podman", "cp", f"{container}:/test/certs/pebble.minica.pem", setup.directory)
        run("podman", "rm", container)

    def start_pebble(self, validity: int) -> None:
        config = {
            "listenAddress": f"127.0.0.1:{self.acme}",
            "managementListenAddress": f"127.0.0.1:{self.management}",
            "certificate": "test/certs/localhost/cert.pem",
            "privateKey": "test/certs/localhost/key.pem",
            "httpPort": self.http,
            "tlsPort": self.https,
            "retryAfter": {"authz": 1, "order": 1},
            "keyAlgorithm": "ecdsa",
            "profiles": {"default": {"description": "", "validityPeriod": validity}},
        }
        file = self.setup.directory / "pebble.json"
        file.write_text(json.dumps({"pebble": config}))
        file.chmod(0o644)
        self.setup.directory.chmod(0o755)
        hosts = ["--add-host", f"{DOMAIN}:127.0.0.1", "--env", "PEBBLE_VA_NOSLEEP=1"]
        self.setup._run("pebble", hosts, [PEBBLE, "-config", "/shared/pebble.json"])

        def load() -> bytes:
            context = ssl._create_unverified_context()
            url = f"https://127.0.0.1:{self.management}/roots/0"
            try:
                with urllib.request.urlopen(url, context=context) as response:
                    return response.read()
            except OSError as error:
                raise AssertionError("Pebble does not answer") from error

        self.root.write_bytes(eventually(load))

    def options(self, http: int, https: int) -> dict[str, object]:
        """For the config file of a node."""
        root = "/shared/pebble.minica.pem"
        server = {"url": f"https://localhost:{self.acme}/dir", "root_certificate": root}
        ports = {"http_listen": f"127.0.0.1:{http}", "https_listen": f"127.0.0.1:{https}"}
        return {"acme_server": server, **ports}

    def get(self, port: int, path: str, **headers: str) -> tuple[http.client.HTTPResponse, bytes]:
        """Fails if the certificate is not the right one."""
        context = ssl.create_default_context(cafile=self.root)
        connection = http.client.HTTPSConnection(DOMAIN, port, context=context, timeout=10)
        with self.connect(port) as stream:
            connection.sock = context.wrap_socket(stream, server_hostname=DOMAIN)
            connection.request("GET", path, headers=headers)
            response = connection.getresponse()
            return response, response.read()

    def connect(self, port: int) -> socket.socket:
        try:
            return socket.create_connection(("127.0.0.1", port), timeout=10)
        except OSError as error:
            raise AssertionError(f"the port {port} is closed") from error

    def certificate(self, port: int) -> dict:
        context = ssl.create_default_context(cafile=self.root)
        with self.connect(port) as stream:
            with context.wrap_socket(stream, server_hostname=DOMAIN) as encrypted:
                return encrypted.getpeercert()

    def is_closed(self, port: int) -> None:
        try:
            self.connect(port).close()
        except AssertionError:
            return
        # No failure of pytest, because `eventually` does not try it again then.
        raise AssertionError(f"the port {port} is open")

    def details(self, url: str) -> dict:
        token = f"Bearer {ADMIN_TOKEN}"
        return self.setup.get(f"{url}/v1/acme/admin/health", Authorization=token)

    def serials(self) -> list[str]:
        """Of all certificates that were issued."""
        result = run("podman", "logs", self.setup.containers["pebble"])
        logs = result.stdout + result.stderr
        return re.findall(r"Issued certificate serial (\w+)", logs)


def without_proof(port: int, path: str) -> tuple[int, str | None]:
    connection = http.client.HTTPConnection("127.0.0.1", port, timeout=10)
    connection.request("GET", path, headers={"Host": "evil.example"})
    response = connection.getresponse()
    response.read()
    connection.close()
    return response.status, response.headers["Location"]


def test_all_nodes_offer_https_with_one_certificate(setup: Setup, browser: Browser) -> None:
    https = Https(setup)
    https.start_pebble(validity=7776000)
    setup.start(**https.options(https.http, https.https))
    other_http, other_https = free_ports(2)
    other = setup.start_other_node(**https.options(other_http, other_https))
    eventually(lambda: https.details(other))
    # Off by default.
    for port in [https.http, https.https, other_http, other_https]:
        https.is_closed(port)

    # Everything that is needed has to be there.
    status, answer = setup.change_settings("acme", {"enabled": True})
    assert status == 422 and "Domain" in answer and "terms" in answer, answer
    status, answer = setup.change_settings("acme", {**SETTINGS, "enabled": True})
    assert status == 200, answer

    token = f"Bearer {ADMIN_TOKEN}"
    ports = [(https.http, https.https), (other_http, other_https)]
    for _, port in ports:
        response, _ = eventually(lambda port=port: https.get(port, "/v1/cluster/admin/status", Authorization=token))
        assert response.status == 200
        assert https.get(port, "/v1/cluster/admin/status")[0].status == 401
        response, content = https.get(port, "/console/")
        assert response.status == 200 and b"<html" in content
        assert https.get(port, "/apps/")[0].status == 200
        # Browsers must not remember certificates of a different server than Let's Encrypt.
        assert response.headers["Strict-Transport-Security"] is None
    # One order for both.
    assert len(https.serials()) == 1
    assert https.certificate(ports[0][1]) == https.certificate(ports[1][1])

    # The port without encryption only leads to the other one.
    for http_port, https_port in ports:
        for path in ["/console/?a=b", "/v1/cluster", "//evil.example/"]:
            expected = f"https://{DOMAIN}:{https_port}{path}"
            assert without_proof(http_port, path) == (307, expected)
        assert without_proof(http_port, "/.well-known/acme-challenge/a") == (404, None)

    # A browser can use it, and the page says how long the certificate is valid.
    context = browser.new_context(ignore_https_errors=True)
    page = context.new_page()
    page.goto(f"http://{DOMAIN}:{https.http}/console/")
    expect(page).to_have_url(re.compile(rf"^https://{DOMAIN}:{https.https}/console/"))
    context.close()

    # The private key is never visible.
    health = https.details(setup.url)
    assert health["status"] == "healthy", health
    details = health["details"]
    assert details["domain"] == DOMAIN and details["valid_until"] and details["renewed_at"]
    settings = setup.get(f"{setup.url}/v1/acme/admin/settings", Authorization=token)
    for text in [json.dumps(health), json.dumps(settings), setup.logs()]:
        assert "PRIVATE KEY" not in text and "BEGIN" not in text

    # The other node still has it without the first one.
    run("podman", "kill", setup.containers["node"])
    assert https.get(other_https, "/console/")[0].status == 200
    run("podman", "start", setup.containers["node"])
    eventually(lambda: https.get(https.https, "/console/"))
    assert len(https.serials()) == 1

    # All ports close again.
    assert setup.change_settings("acme", {"enabled": False})[0] == 200
    for pair in ports:
        for port in pair:
            eventually(lambda port=port: https.is_closed(port))


def test_renews_the_certificate_without_a_restart(setup: Setup) -> None:
    https = Https(setup)
    https.start_pebble(validity=45)
    # The port is taken at first.
    with socket.create_server(("127.0.0.1", https.https)):
        setup.start(**https.options(https.http, https.https))
        assert setup.change_settings("acme", {**SETTINGS, "enabled": True})[0] == 200

        def is_taken() -> None:
            health = https.details(setup.url)
            assert health["status"] == "degraded", health
            assert f"The port {https.https} can not be used" in (health["details"]["error"] or "")

        eventually(is_taken)
    first = eventually(lambda: https.certificate(https.https))

    def is_renewed() -> None:
        assert https.certificate(https.https)["serialNumber"] != first["serialNumber"]

    eventually(is_renewed, timeout=60)


def test_shows_why_there_is_no_certificate(setup: Setup) -> None:
    https = Https(setup)
    https.start_pebble(validity=7776000)
    # Nothing answers where the server looks for the proof.
    [wrong] = free_ports(1)
    setup.start(**https.options(wrong, https.https))
    assert setup.change_settings("acme", {**SETTINGS, "enabled": True})[0] == 200

    def has_failed() -> None:
        health = https.details(setup.url)
        assert health["status"] == "degraded", health
        assert "check of the domain failed" in (health["details"]["error"] or ""), health

    eventually(has_failed)
    https.is_closed(https.https)


def test_settings_3_the_config_file_can_turn_on_https(setup: Setup, browser: Browser) -> None:
    https = Https(setup)
    https.start_pebble(validity=7776000)
    values = {"enabled": True, "domain": DOMAIN, "accept-terms": True}
    options = https.options(https.http, https.https)
    setup.start(**options, modules={"acme": {"default": values}})
    eventually(lambda: https.get(https.https, "/console/"))

    status, answer = setup.change_settings("acme", {"enabled": False})
    assert (status, answer) == (422, "Use HTTPS: it is set in the config file.")
    status, answer = setup.change_settings("acme", {"email": "admin@example.org"})
    assert status == 200, answer
    assert sorted(json.loads(answer)["from_file"]) == sorted(values)

    page = setup.open(browser)
    page.get_by_label("Admin token").fill(ADMIN_TOKEN)
    page.get_by_role("button", name="Log in").click()
    expect_logged_in(page)
    page.get_by_role("navigation", name="Modules").get_by_role("link", name="HTTPS").click()
    expect(page.get_by_label("Use HTTPS")).to_be_disabled()
    expect(page.get_by_label("Domain", exact=True)).to_have_value(DOMAIN)
    expect(page.get_by_label("Domain", exact=True)).to_be_disabled()
    expect(page.get_by_label("Email address")).to_be_editable()

    # Nothing of the file was stored.
    file = setup.directory / "node.yaml"
    file.write_text(json.dumps(setup.config | options))
    setup.restart()
    token = f"Bearer {ADMIN_TOKEN}"
    settings = setup.get(f"{setup.url}/v1/acme/admin/settings", Authorization=token)
    assert "from_file" not in settings
    expected = {"enabled": False, "domain": "", "email": "admin@example.org"}
    assert settings["values"] == expected | {"accept-terms": False, "test-server": False}
    https.is_closed(https.https)
