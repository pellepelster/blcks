"""Uses a real node with the CLI, see `mise run cli`."""

import json
import subprocess

from cluster import ADMIN_TOKEN, eventually, run
from test_https import DOMAIN, Https
from web_app import Setup, free_ports


def cli(
    setup: Setup, *arguments: str, token: str = ADMIN_TOKEN, given: str = "", url: str | None = None
) -> subprocess.CompletedProcess[str]:
    """In the container of the node, which uses the network of the host."""
    environment = ["--env", f"BLCKS_ADMIN_TOKEN={token}", "--env", f"BLCKS_URL={url or setup.url}"]
    node = setup.containers["node"]
    command = ["podman", "exec", "--interactive", *environment, node, "blcks-cli", *arguments]
    return run(*command, check=False, input=given)


def works(setup: Setup, *arguments: str, given: str = "") -> str:
    result = cli(setup, *arguments, given=given)
    assert result.returncode == 0, result.stderr
    return result.stdout


def fails(setup: Setup, *arguments: str, **options: str) -> str:
    result = cli(setup, *arguments, **options)
    assert (result.returncode, result.stdout) == (1, ""), result
    return result.stderr


def test_users_and_keys(setup: Setup) -> None:
    setup.start()
    assert works(setup, "whoami").splitlines()[1].split() == ["admin", "admin"]
    assert "node" in works(setup, "cluster", "status")
    health = works(setup, "health")
    assert "session-authority" in health
    assert json.loads(works(setup, "users", "health", "--json"))["name"] == "Users"
    assert "used_bytes" in works(setup, "node-data", "health")
    fails(setup, "unknown", "health")

    works(setup, "users", "add", "Ada@example.org", "--name", "Ada")
    assert "email: " in fails(setup, "users", "add", "ada@example.org")
    [user] = json.loads(works(setup, "users", "list", "--json"))
    assert (user["email"], user["name"]) == ("ada@example.org", "Ada")
    works(setup, "users", "sign-out", "ADA@example.org")
    # Nothing is deleted without being asked.
    assert "--yes" in fails(setup, "users", "delete", "ada@example.org")
    works(setup, "users", "delete", "ada@example.org", "--yes")
    eventually(lambda: _is_empty(setup))
    assert "there is no user" in fails(setup, "users", "delete", "ada@example.org", "--yes")

    works(setup, "cluster", "kv", "set", "a/b c", given="line 1\nline 2")
    assert works(setup, "cluster", "kv", "get", "a/b c") == "line 1\nline 2"
    works(setup, "cluster", "kv", "delete", "a/b c", "--yes")
    fails(setup, "cluster", "kv", "get", "a/b c")
    assert "belongs to a module" in fails(setup, "cluster", "kv", "get", "modules/mail/default/configuration")

    assert "BLCKS_ADMIN_TOKEN" in fails(setup, "whoami", token="wrong")
    assert "BLCKS_ADMIN_TOKEN" in fails(setup, "whoami", token="")
    assert "https://" in fails(setup, "whoami", url="http://example.org")
    [login] = json.loads(works(setup, "api", "get", "/v1/logins"))[:1]
    assert login["path"] == "login/admin-token"
    # Only the app code is wrong, not the token.
    error = fails(setup, "api", "post", "/v1/logins/app", '{"code": "x"}')
    assert "code: " in error and "BLCKS_ADMIN_TOKEN" not in error


def _is_empty(setup: Setup) -> None:
    assert json.loads(works(setup, "users", "list", "--json")) == []


def _is_off(setup: Setup) -> None:
    assert setup.health()["enabled"] is False


def test_cli_1_module_6_module_8_configuration(setup: Setup) -> None:
    setup.start()
    assert "vision-model" in works(setup, "modules")
    works(setup, "mail", "disable")
    values = works(setup, "mail", "config").splitlines()
    assert ["enabled", "false"] in [value.split() for value in values]

    error = fails(setup, "mail", "config", "password=visible")
    assert "secret" in error and "visible" not in error
    answer = works(setup, "openrouter", "config", "api-key", given="private-key\n")
    assert "(secret)" in answer and "private-key" not in answer
    works(setup, "login", "email", "disable")
    eventually(lambda: _is_off(setup))
    values = json.loads(works(setup, "openrouter", "config", "--json"))
    assert values["secrets"] == {"api-key": True}

    error = fails(setup, "mail", "config", "port=1234567", "encryption=x")
    assert "port: " in error and "encryption: " in error
    assert "only: enabled, host" in fails(setup, "mail", "config", "unknown=1")
    assert "true or false" in fails(setup, "mail", "config", "enabled=on")
    assert "openrouter" in fails(setup, "unknown", "enable")


def test_sets_up_https(setup: Setup) -> None:
    https = Https(setup)
    https.start_pebble(validity=7776000)
    setup.start(parameters=https.parameters(https.http, https.https))
    result = cli(setup, "acme", "setup", DOMAIN)
    assert result.returncode == 2 and "--accept-terms" in result.stderr
    assert "domain: " in fails(setup, "acme", "setup", "example", "--accept-terms")
    answer = works(setup, "acme", "setup", DOMAIN, "--accept-terms")
    assert f"https://{DOMAIN} has a certificate until" in answer
    eventually(lambda: https.get(https.https, "/v1/logins"))


def test_tells_why_there_is_no_https(setup: Setup) -> None:
    https = Https(setup)
    https.start_pebble(validity=7776000)
    # Pebble asks for the proof at a port that the node does not use.
    [other] = free_ports(1)
    setup.start(parameters=https.parameters(other, https.https))
    error = fails(setup, "acme", "setup", DOMAIN, "--accept-terms")
    assert "error: " in error, error
