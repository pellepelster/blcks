import json
import re
import subprocess
from pathlib import Path

from cluster import ADMIN_TOKEN, OTHER_SECRET, SECRET, Cluster, Container, Node, eventually
from openapi import assert_described, error_codes


def write_eventually(node: Node, key: str, value: str) -> None:
    def write() -> None:
        assert node.write(key, value) == 204

    eventually(write)


def fetch(node: Node, path: str, *options: str) -> tuple[str, str]:
    """Requests a path of the HTTP API without the admin token."""
    url = f"http://127.0.0.1:9090{path}"
    result = node.execute("curl", "--silent", "--write-out", "\n%{method} %{http_code}", *options, url)
    content, _, end = result.stdout.rpartition("\n")
    method, status = end.split()
    assert_described(method, path, int(status), content)
    return status, content


def assert_status(node: Node, status: str) -> dict:
    health = node.health()
    assert health["status"] == status, health
    return health


def test_all_nodes_reachable(cluster: Cluster) -> None:
    nodes = cluster.start_healthy("node1", "node2", "node3")

    write_eventually(nodes[1], "key", "value")
    eventually(lambda: cluster.assert_replicated("key", "value"))

    def check() -> None:
        for node in nodes:
            health = node.health()
            assert health["quorum"] == {"voters": 3, "reachable_voters": 3, "available": True}
            assert node.view_of(node, health)["reachability"] == "self"
            roles = [n["raft"]["role"] for n in health["nodes"]]
            assert sorted(roles) == ["follower", "follower", "leader"]
            assert all(n["entries_behind"] == 0 for n in health["nodes"])
            for other in nodes:
                if other is not node:
                    view = node.view_of(other, health)
                    assert view["reachability"] == "direct"
                    assert view["round_trip_ms"] > 0
                    assert view["connections"]

    eventually(check)


def test_api_requires_the_admin_token(cluster: Cluster) -> None:
    [node] = cluster.start("node1")

    def bearer(token: str) -> list[str]:
        return ["--header", f"Authorization: Bearer {token}"]

    for path in ("/v1/cluster/admin/status", "/v1/cluster/admin/kv/key", "/v1/admin/health", "/v1/cluster/admin/health"):
        for header in ([], bearer("wrong"), bearer(SECRET)):
            status, content = fetch(node, path, *header)
            assert (status, error_codes(content)) == ("401", ["api.unauthorized"])
    status, content = fetch(node, "/v1/admin/health", *bearer(ADMIN_TOKEN))
    assert status == "200"
    health = json.loads(content)
    assert health["status"] == "healthy"
    assert set(health) == {"status", "nodes"}
    [own] = health["nodes"]
    assert (own["id"], own["self"], own["status"]) == (node.id, True, "healthy")
    assert set(own["modules"]) == {"acme", "cluster", "admin-token", "email", "mail", "module-settings", "node-data", "openrouter", "session-authority", "users"}
    assert fetch(node, "/v1/unknown/admin/health", *bearer(ADMIN_TOKEN))[0] == "404"


def test_login_with_the_admin_token(cluster: Cluster) -> None:
    [node] = cluster.start("node1")
    path = "/v1/login/admin-token"

    def log_in(token: str) -> tuple[str, str]:
        content_type = ("--header", "Content-Type: application/json")
        data = ("--data-raw", json.dumps({"token": token}))
        return fetch(node, f"{path}/complete", *content_type, *data)

    # The dummy user is not part of a release, so its login is not known, and needs a token.
    status, content = fetch(node, "/v1/logins")
    assert (status, [login["id"] for login in json.loads(content)]) == ("200", ["admin-token"])
    assert fetch(node, "/v1/login/dummy-user/begin", "--request", "POST")[0] == "401"

    status, content = fetch(node, f"{path}/begin", "--request", "POST")
    assert (status, json.loads(content)["fields"][0]["name"]) == ("200", "token")
    status, content = log_in(SECRET)
    assert (status, error_codes(content)) == ("401", ["api.login_rejected"])
    status, content = log_in(ADMIN_TOKEN)
    assert (status, json.loads(content)["token"]) == ("200", ADMIN_TOKEN)


def run_with_config(
    node: Node, config: str, *options: str, mode: str = "600"
) -> subprocess.CompletedProcess[str]:
    """Runs another blcks in the container of a node, with its own config file."""
    script = 'printf "%s" "$1" >/tmp/config.yaml; chmod "$2" /tmp/config.yaml; shift 2; exec "$@"'
    command = ["timeout", "10", "blcks", "--config", "/tmp/config.yaml", *options]
    return node.execute("sh", "-c", script, "sh", config, mode, *command, check=False)


def test_rejects_unsuitable_config_files(cluster: Cluster) -> None:
    [node] = cluster.start("node1")
    secret = f"cluster_secret: {SECRET}\n"

    def start(config: str, *options: str, mode: str = "600") -> str:
        result = run_with_config(node, config, "--cluster-bootstrap", *options, mode=mode)
        assert result.returncode == 2, result
        assert SECRET not in result.stderr
        return result.stderr

    assert "`admin_token` is missing" in start(secret, "--ui")
    assert "`admin_token` is missing" in start(secret, "--api", "127.0.0.1:9091")
    weak = start(secret + "admin_token: hunter2", "--ui")
    assert "`admin_token` is too weak" in weak
    assert "hunter2" not in weak
    assert "printable ASCII" in start(secret + f'admin_token: "{ADMIN_TOKEN} "', "--ui")
    jwt = start(secret + f"admin_token: eyJ{ADMIN_TOKEN}.e30.{ADMIN_TOKEN}", "--ui")
    assert "`admin_token` must not be a JWT" in jwt
    same = start(secret + f"admin_token: {SECRET}", "--ui")
    assert "must be different from `cluster_secret`" in same

    assert "`cluster_secret` is missing" in start("")
    assert "`cluster_secret` is too weak" in start("cluster_secret: hunter2")
    assert "`cluster_listen` of the config file" in start(secret + "cluster_listen: nowhere")
    assert "run `blcks rotate-secret`" in start(secret + f"new_cluster_secret: {OTHER_SECRET}")
    assert "line 2, column 1: unknown setting" in start(secret + "unknown: 1")
    # Only what forms the cluster (SETTINGS-4).
    assert "line 2, column 1: unknown setting" in start(secret + "modules: {}")
    assert "other users can access it" in start(secret, mode="644")
    in_data_dir = secret + "controller_data_dir: /tmp\n"
    assert "in the data directory" in start(in_data_dir)
    # Parameters win.
    other = ("--controller-data-dir", "/tmp/unused", "--api", "0.0.0.0:1")
    assert "must be a loopback address" in start(in_data_dir, *other)
    # Also those of the modules (MODULE-10).
    missing = start(secret, "--acme-server", "https://localhost")
    assert "--acme-root-certificate: it is needed" in missing

    # Secrets are only read from the config file, and mistakes do not print them.
    for unknown in (["--secret", SECRET], [f"--secret={SECRET}"], ["--admin-token", SECRET]):
        assert "unexpected argument" in start(secret, *unknown)

    assert "--config is required" in node.execute("blcks", check=False).stderr


def test_secrets_can_not_be_seen_by_other_processes(cluster: Cluster) -> None:
    [node] = cluster.start("node1")
    process = node.execute("pidof", "blcks").stdout.strip()
    arguments = node.execute("cat", f"/proc/{process}/cmdline").stdout
    assert "--config" in arguments
    assert SECRET not in arguments
    # Neither can be read, although it is the same user.
    for file in ("environ", "mem"):
        result = node.execute("cat", f"/proc/{process}/{file}", check=False)
        assert "Permission denied" in result.stderr, result
    limits = node.execute("cat", f"/proc/{process}/limits").stdout
    assert re.search(r"Max core file size +0 +0 ", limits), limits
    assert "could be written to swap" not in node.logs()


def test_web_app(cluster: Cluster) -> None:
    [node] = cluster.start("node1")
    status, page = fetch(node, "/console/")
    assert status == "200"
    # The browser only accepts the styles of the app if the nonce is the one from the header.
    nonces = re.findall(r'<blcks-root ngcspnonce="([0-9a-f]{32})">', page)
    assert len(nonces) == 1
    headers = fetch(node, "/console/", "--dump-header", "-", "--output", "/dev/null")[1].lower()
    assert "x-frame-options: deny" in headers
    assert re.search(r"content-security-policy: .*style-src 'self' 'nonce-[0-9a-f]{32}';", headers)
    assert nonces[0] not in headers

    def without_nonce(content: str) -> str:
        return re.sub(r'nonce="[0-9a-f]{32}"', "", content)

    # Pages of the app can be opened directly, but typos in API paths are not hidden.
    status, other_page = fetch(node, "/console/status")
    assert status == "200"
    assert without_nonce(other_page) == without_nonce(page)
    # Nothing else is at other paths, only the root leads to the app.
    redirect = fetch(node, "/", "--dump-header", "-")
    assert redirect[0] == "307" and "location: /console/" in redirect[1].lower()
    assert fetch(node, "/status") == ("404", "")
    assert fetch(node, "/v1/unknown")[0] == "401"
    assert node.request("GET", "/v1/unknown")[0] == 404

    scripts = re.findall(r'src="(main-[^"]+\.js)"', page)
    assert scripts
    for script in scripts:
        assert fetch(node, f"/console/{script}")[0] == "200"
    assert fetch(node, "/console/main-outdated.js")[0] == "404"


def test_api_description(cluster: Cluster) -> None:
    [node] = cluster.start("node1")
    status, page = fetch(node, "/console/swagger/index.html")
    assert status == "200"
    files = re.findall(r'(?:src|href)="([\w-]+\.(?:js|css))"', page)
    assert "swagger-ui-bundle.js" in files and "swagger-initializer.js" in files
    for file in files:
        status, content = fetch(node, f"/console/swagger/{file}")
        assert status == "200" and content, file
        for font in re.findall(r"url\('(fonts/[^']+)'\)", content):
            # Not a text, so only its status can be read.
            assert fetch(node, f"/console/swagger/{font}", "--output", "/dev/null")[0] == "200", font
    # Without a hash in the name, it can change with a new version.
    headers = fetch(node, "/console/swagger/swagger-ui.css", "--head")[1].lower()
    assert "cache-control: no-cache" in headers

    status, description = fetch(node, "/console/swagger/openapi.json")
    assert status == "200"
    assert description.strip() == (Path(__file__).parents[2] / "openapi.json").read_text().strip()


def test_node_behind_nat(cluster: Cluster) -> None:
    public, private = cluster.start_healthy("node1", "nat_a")

    assert private.can_ping(cluster.public(11))
    private_address = f"198.19.{cluster.network}.10"
    assert not public.can_ping(private_address)

    view = public.view_of(private)
    assert view["reachability"] == "direct"
    assert view["address"] is None
    assert not view["voter"]
    # The only connection was opened by the node behind the NAT, with the address of the router.
    assert [c["direction"] for c in view["connections"]] == ["incoming"]
    assert view["connections"][0]["remote_address"].startswith(f"{cluster.public(21)}:")
    connections = private.view_of(public)["connections"]
    assert [c["direction"] for c in connections] == ["outgoing"]

    # Works in both directions
    write_eventually(public, "from-public", "1")
    eventually(lambda: cluster.assert_replicated("from-public", "1"))
    write_eventually(private, "from-private", "2")
    eventually(lambda: cluster.assert_replicated("from-private", "2"))


def test_nodes_behind_different_nats(cluster: Cluster) -> None:
    public, a, b = cluster.start_healthy("node1", "nat_a", "nat_b")

    for node, other in ((a, b), (b, a)):
        view = node.view_of(other)
        assert view["reachability"] == "indirect"
        assert view["reachable_via"] == [cluster.ids["node1"]]
        assert view["raft"] is None
    assert public.view_of(a)["reachability"] == "direct"
    assert public.view_of(b)["reachability"] == "direct"

    def check_reports() -> None:
        for node, other in ((a, b), (b, a)):
            nodes = node.cluster_health()
            assert set(nodes) == set(cluster.ids.values())
            for status in nodes.values():
                assert status["error"] is None, status
                assert set(status["modules"]) == {"acme", "cluster", "admin-token", "email", "mail", "module-settings", "node-data", "openrouter", "session-authority", "users"}
                details = status["modules"]["node-data"]["details"]
                assert details["files"] and details["used_bytes"] and details["free_bytes"]
            assert nodes[cluster.ids[other.service]]["via"] == cluster.ids["node1"]

    eventually(check_reports)

    write_eventually(a, "key", "value")
    eventually(lambda: cluster.assert_replicated("key", "value"))


def test_public_node_down(cluster: Cluster) -> None:
    public, private = cluster.start_healthy("node1", "nat_a")
    write_eventually(public, "key", "before")
    eventually(lambda: cluster.assert_replicated("key", "before"))

    public.kill()
    health = eventually(lambda: assert_status(private, "unavailable"))
    assert private.view_of(public, health)["reachability"] == "unreachable"
    assert private.write("key", "lost") in (503, 504)
    assert private.read("key") == "before"

    public.start()
    eventually(cluster.assert_healthy)
    write_eventually(private, "key", "after")
    eventually(lambda: cluster.assert_replicated("key", "after"))


def test_nat_loses_its_state(cluster: Cluster) -> None:
    """Like a restarted router: packets of known connections are dropped without an error."""
    public, private = cluster.start_healthy("node1", "nat_a")
    before = public.view_of(private)["connections"][0]["remote_address"]

    cluster.routers["router_a"].execute("conntrack", "--flush")

    def reconnected() -> None:
        view = public.view_of(private)
        assert view["reachability"] == "direct"
        assert before not in [c["remote_address"] for c in view["connections"]]

    eventually(reconnected)
    write_eventually(public, "key", "value")
    eventually(lambda: cluster.assert_replicated("key", "value"))


def test_nat_changes_its_public_address(cluster: Cluster) -> None:
    public, private = cluster.start_healthy("node1", "nat_a")
    router = cluster.routers["router_a"]
    old, new = cluster.public(21), cluster.public(99)
    addresses = json.loads(router.execute("ip", "-json", "-4", "address", "show").stdout)
    device = next(
        d["ifname"] for d in addresses if old in [a["local"] for a in d["addr_info"]]
    )

    router.execute("ip", "address", "add", f"{new}/24", "dev", device)
    router.execute("ip", "address", "delete", f"{old}/24", "dev", device)
    # Deleting the primary address can remove others in the same network as well.
    router.execute("ip", "address", "replace", f"{new}/24", "dev", device)

    def reconnected() -> None:
        connections = public.view_of(private)["connections"]
        assert [c["remote_address"].split(":")[0] for c in connections] == [new]

    eventually(reconnected)
    write_eventually(private, "key", "value")
    eventually(lambda: cluster.assert_replicated("key", "value"))


def test_firewall_rejects_incoming_connections(cluster: Cluster) -> None:
    """The announced address does not work, but the connection opened by the node does."""
    node, firewalled = cluster.start_healthy("node1", "firewalled")

    view = node.view_of(firewalled)
    assert view["voter"]
    assert view["reachability"] == "direct"
    assert [c["direction"] for c in view["connections"]] == ["incoming"]

    # Both votes are required, so this only works if messages pass in both directions.
    write_eventually(node, "key", "value")
    eventually(lambda: cluster.assert_replicated("key", "value"))


def test_leader_crashes(cluster: Cluster) -> None:
    nodes = cluster.start_healthy("node1", "node2", "node3", "nat_a")
    old_leader = cluster.leader(nodes[0])
    others = [node for node in nodes if node is not old_leader]

    old_leader.kill()
    # Also covers the node behind the NAT, which has to find the new leader.
    for node in others:
        health = eventually(lambda n=node: assert_status(n, "degraded"))
        assert health["leader"] != cluster.ids[old_leader.service]
        assert health["quorum"] == {"voters": 3, "reachable_voters": 2, "available": True}
        assert node.view_of(old_leader, health)["reachability"] == "unreachable"
    write_eventually(others[-1], "key", "value")

    old_leader.start()
    eventually(cluster.assert_healthy)
    eventually(lambda: cluster.assert_replicated("key", "value"))


def test_leader_is_partitioned(cluster: Cluster) -> None:
    nodes = cluster.start_healthy("node1", "node2", "node3")
    old_leader = cluster.leader(nodes[0])
    majority = [node for node in nodes if node is not old_leader]
    addresses = {"node1": 11, "node2": 12, "node3": 13}

    old_leader.block(*(cluster.public(addresses[node.service]) for node in majority))
    eventually(lambda: assert_status(old_leader, "unavailable"))
    # Only the side with the majority accepts changes, so they can not contradict each other.
    assert old_leader.write("key", "minority") in (503, 504)
    for node in majority:
        eventually(lambda n=node: assert_status(n, "degraded"))
    write_eventually(majority[0], "key", "majority")

    old_leader.unblock()
    eventually(cluster.assert_healthy)
    eventually(lambda: cluster.assert_replicated("key", "majority"))


def test_connection_between_two_nodes_is_broken(cluster: Cluster) -> None:
    """Both nodes still reach the third one, so the cluster has to stay available."""
    node1, node2, node3 = cluster.start_healthy("node1", "node2", "node3")

    node2.block(cluster.public(13))

    def check() -> None:
        for node, other in ((node2, node3), (node3, node2)):
            health = assert_status(node, "degraded")
            view = node.view_of(other, health)
            assert view["reachability"] == "indirect"
            assert view["reachable_via"] == [cluster.ids["node1"]]

    eventually(check)
    for number, node in enumerate((node1, node2, node3)):
        write_eventually(node, "key", str(number))
    eventually(lambda: node1.read("key") == "2")

    node2.unblock()
    eventually(cluster.assert_healthy)
    eventually(lambda: cluster.assert_replicated("key", "2"))


def test_majority_is_lost(cluster: Cluster) -> None:
    node1, node2, node3 = cluster.start_healthy("node1", "node2", "node3")

    def check_all_reported() -> None:
        assert all(status["status"] for status in node1.cluster_health().values())

    eventually(check_all_reported)
    node2.kill()
    node3.kill()
    health = eventually(lambda: assert_status(node1, "unavailable"))
    assert health["quorum"] == {"voters": 3, "reachable_voters": 1, "available": False}

    def check_reports() -> None:
        nodes = node1.cluster_health()
        assert nodes[cluster.ids["node1"]]["error"] is None
        assert nodes[cluster.ids["node1"]]["status"] == "unavailable"
        for lost in ("node2", "node3"):
            status = nodes[cluster.ids[lost]]
            assert status["status"] is not None
            assert status["error"] is not None

    eventually(check_reports)
    assert node1.write("key", "lost") in (503, 504)

    node2.start()
    eventually(lambda: assert_status(node1, "degraded"))
    write_eventually(node1, "key", "value")


def test_slow_and_lossy_network(cluster: Cluster) -> None:
    nodes = cluster.start_healthy("node1", "node2", "node3", "nat_a")
    for node in nodes:
        [route] = json.loads(node.execute("ip", "-json", "route", "get", cluster.public(1)).stdout)
        options = ["delay", "100ms", "20ms", "loss", "2%"]
        node.execute("tc", "qdisc", "add", "dev", route["dev"], "root", "netem", *options)

    def check() -> None:
        # Delayed in both directions
        assert nodes[0].view_of(nodes[1])["round_trip_ms"] > 150

    eventually(check)
    for number in range(5):
        write_eventually(nodes[number % 4], f"key-{number}", "x" * 100_000)
    for number in range(5):
        eventually(lambda n=number: cluster.assert_replicated(f"key-{n}", "x" * 100_000))
    eventually(cluster.assert_healthy)


def test_node_with_a_different_secret(cluster: Cluster) -> None:
    [node] = cluster.start_healthy("node1")
    cluster._up("intruder")

    def rejected() -> None:
        assert "peer uses a different secret" in node.logs()

    eventually(rejected)
    health = assert_status(node, "healthy")
    assert [n["id"] for n in health["nodes"]] == [cluster.ids["node1"]]


def test_node_ids_are_unique(cluster: Cluster) -> None:
    node1, node2 = cluster.start_healthy("node1", "node2", "nat_a")[:2]
    # The default is the hostname.
    assert (node1.id, node2.id) == ("node1", "node2")

    cluster._up("duplicate")
    duplicate = Container(cluster, "duplicate")

    def stopped() -> None:
        assert duplicate.exit_code() == 1

    eventually(stopped)
    assert "another node of the cluster already has the ID node2" in duplicate.logs()
    # The nodes that were there before are not affected.
    eventually(cluster.assert_healthy)


def test_rotates_the_secret(cluster: Cluster, tmp_path: Path) -> None:
    nodes = cluster.start_healthy("node1", "node2", "node3")
    write_eventually(nodes[0], "key", "value")
    eventually(lambda: cluster.assert_replicated("key", "value"))

    config = f"cluster_secret: {SECRET}\nnew_cluster_secret: {OTHER_SECRET}\n"
    result = run_with_config(nodes[0], config, "--controller-data-dir", "/data", "rotate-secret")
    assert result.returncode == 1
    assert "used by another process" in result.stderr

    new_secret = tmp_path / "new-secret"
    new_secret.write_text(OTHER_SECRET)
    for node in nodes:
        node.kill()
    # The second time, the secret was already changed.
    for _ in range(2):
        for node in nodes:
            node.copy(new_secret, "/new-secret")
            node.start()
        eventually(cluster.assert_healthy)
        cluster.assert_replicated("key", "value")
        for node in nodes:
            node.kill()

    nodes[0].start()
    eventually(lambda: nodes[0].id)
    assert "ok, 0 objects changed" in nodes[0].logs()
    nodes[0].execute("cp", "-r", "/data", "/tmp/copy")
    result = run_with_config(nodes[0], f"cluster_secret: {SECRET}", "--controller-data-dir", "/tmp/copy")
    assert result.returncode == 1
    assert "different secret" in result.stderr
