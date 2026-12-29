"""Controls the containers of a single test."""

import json
import os
import subprocess
import sys
import time
from collections.abc import Callable
from pathlib import Path

from openapi import assert_described

DIRECTORY = Path(__file__).parent
PODMAN_COMPOSE = Path(sys.executable).parent / "podman-compose"
SECRET = "9f86d081884c7d659a2feaa0c55ad015a3bf4f1b2b0b822cd15d6c15b0f00a08"
OTHER_SECRET = "60303ae22b998861bce3b28f33eec1be758a213c86c93c076dbe9f558c11c752"
ADMIN_TOKEN = "fd61a03af4f77d870fc21e05e7e80678095c92d808cfb3b5c279ee04c74aca13"


def run(*command: object, check: bool = True, **options) -> subprocess.CompletedProcess[str]:
    result = subprocess.run(
        [str(part) for part in command],
        text=True,
        stdout=subprocess.PIPE,
        stderr=subprocess.PIPE,
        timeout=options.pop("timeout", 120),
        **options,
    )
    if check and result.returncode != 0:
        raise RuntimeError(f"{command} failed:\n{result.stdout}\n{result.stderr}")
    return result


def compose(project: str, network: int, *arguments: str, **options) -> None:
    environment = os.environ | {
        "N": str(network),
        "SECRET": SECRET,
        "OTHER_SECRET": OTHER_SECRET,
        "ADMIN_TOKEN": ADMIN_TOKEN,
    }
    file = DIRECTORY / "compose.yaml"
    run(PODMAN_COMPOSE, "-p", project, "-f", file, *arguments, env=environment, **options)


def eventually[T](check: Callable[[], T], timeout: float = 45) -> T:
    """Repeats a check with assertions until it passes."""
    deadline = time.monotonic() + timeout
    while True:
        try:
            return check()
        except (AssertionError, ApiUnavailable):
            if time.monotonic() > deadline:
                raise
            time.sleep(0.5)


class ApiUnavailable(Exception):
    pass


class Container:
    def __init__(self, cluster: "Cluster", service: str):
        self.cluster = cluster
        self.service = service
        labels = {
            "com.docker.compose.project": cluster.project,
            "com.docker.compose.service": service,
        }
        filters = [f"--filter=label={key}={value}" for key, value in labels.items()]
        self.container = run("podman", "ps", "--all", "--quiet", *filters).stdout.strip()
        assert self.container, f"no container for {service}"

    def execute(self, *command: object, check: bool = True) -> subprocess.CompletedProcess[str]:
        return run("podman", "exec", self.container, *command, check=check)

    def logs(self) -> str:
        result = run("podman", "logs", self.container, check=False)
        return result.stdout + result.stderr

    def kill(self) -> None:
        run("podman", "kill", self.container)

    def start(self) -> None:
        run("podman", "start", self.container)

    def copy(self, source: Path, target: str) -> None:
        """Also works while the container is stopped."""
        run("podman", "cp", source, f"{self.container}:{target}")

    def exit_code(self) -> int | None:
        """The exit code of the container, or None if it is still running."""
        state = json.loads(run("podman", "inspect", self.container).stdout)[0]["State"]
        return None if state["Running"] else state["ExitCode"]

    def can_ping(self, address: str) -> bool:
        result = self.execute("ping", "-c", 1, "-W", 1, address, check=False)
        return result.returncode == 0


class Node(Container):
    """A container that runs blcks. The API is only available inside of it."""

    def request(
        self, method: str, path: str, body: str | None = None, content_type: str = "text/plain"
    ) -> tuple[int, str]:
        command = ["curl", "--silent", "--max-time", "15", "--request", method]
        command += ["--header", f"Authorization: Bearer {ADMIN_TOKEN}"]
        command += ["--write-out", "\n%{http_code}", f"http://127.0.0.1:9090{path}"]
        if body is not None:
            command += ["--header", f"Content-Type: {content_type}", "--data-raw", body]
        result = self.execute(*command, check=False)
        if result.returncode != 0:
            raise ApiUnavailable(f"{self.service}: curl failed with {result.returncode}")
        content, _, status = result.stdout.rpartition("\n")
        assert_described(method, path, int(status), content)
        return int(status), content

    def health(self) -> dict:
        status, content = self.request("GET", "/v1/cluster/admin/health")
        health = json.loads(content)
        assert status == (503 if health["status"] == "unavailable" else 200)
        assert health["details"]["status"] == health["status"]
        return health["details"]

    def cluster_health(self) -> dict[str, dict]:
        """The last known health of all nodes, by their ID."""
        status, content = self.request("GET", "/v1/admin/health")
        health = json.loads(content)
        assert status == (503 if health["status"] == "unavailable" else 200)
        return {node["id"]: node for node in health["nodes"]}

    @property
    def id(self) -> str:
        return self.health()["node_id"]

    def view_of(self, other: "Node", health: dict | None = None) -> dict:
        """What this node knows about another one."""
        health = health or self.health()
        other_id = self.cluster.ids[other.service]
        views = [node for node in health["nodes"] if node["id"] == other_id]
        assert views, f"{self.service} does not know {other.service}: {health}"
        return views[0]

    def write(self, key: str, value: str) -> int:
        return self.request("PUT", f"/v1/cluster/admin/kv/{key}", value)[0]

    def read(self, key: str) -> str | None:
        status, content = self.request("GET", f"/v1/cluster/admin/kv/{key}")
        return content if status == 200 else None

    def block(self, *others: str) -> None:
        """Silently drops all packets from and to these addresses."""
        rules = ["table inet partition {}", "flush table inet partition"]
        rules += ["table inet partition {"]
        for hook, field in (("input", "saddr"), ("output", "daddr")):
            rules += [f"chain {hook} {{ type filter hook {hook} priority -10;"]
            rules += [f"ip {field} {{ {', '.join(others)} }} drop", "}"]
        rules += ["}"]
        self.execute("nft", "\n".join(rules))

    def unblock(self) -> None:
        self.execute("nft", "delete table inet partition")


class Cluster:
    def __init__(self, project: str, network: int):
        self.project = project
        self.network = network
        self.nodes: dict[str, Node] = {}
        self.routers: dict[str, Container] = {}
        self.ids: dict[str, str] = {}

    def public(self, host: int) -> str:
        return f"198.18.{self.network}.{host}"

    def start(self, *services: str) -> list[Node]:
        """Starts nodes, and the routers they need."""
        routers = [s.replace("nat_", "router_") for s in services if s.startswith("nat_")]
        if routers:
            self._up(*routers)
            for router in routers:
                self.routers[router] = Container(self, router)
                eventually(lambda r=router: self._assert_ready(self.routers[r]))
        self._up(*services)
        started = []
        for service in services:
            node = Node(self, service)
            self.nodes[service] = node
            self.ids[service] = eventually(lambda n=node: n.id)
            started.append(node)
        return started

    def start_healthy(self, *services: str) -> list[Node]:
        """Starts nodes, and waits until all of them are part of a healthy cluster."""
        nodes = self.start(*services)
        eventually(self.assert_healthy)
        return nodes

    def assert_healthy(self) -> None:
        for node in self.nodes.values():
            health = node.health()
            assert health["status"] == "healthy", (node.service, health)
            assert {n["id"] for n in health["nodes"]} == set(self.ids.values())
            for other in health["nodes"]:
                assert other["voter"] == (other["address"] is not None), health

    def assert_replicated(self, key: str, value: str) -> None:
        for node in self.nodes.values():
            assert node.read(key) == value, node.service

    def leader(self, observer: Node) -> Node:
        leader = observer.health()["leader"]
        names = [name for name, node_id in self.ids.items() if node_id == leader]
        assert names, f"unknown leader {leader}"
        return self.nodes[names[0]]

    def logs(self) -> str:
        containers = [*self.routers.values(), *self.nodes.values()]
        return "\n".join(f"--- {c.service}\n{c.logs()}" for c in containers)

    def _up(self, *services: str) -> None:
        compose(self.project, self.network, "up", "--detach", "--no-build", "--no-deps", *services)

    @staticmethod
    def _assert_ready(router: Container) -> None:
        assert "router is ready" in router.logs()
