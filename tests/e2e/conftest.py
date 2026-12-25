import os
from collections.abc import Iterator

import pytest

from cluster import Cluster, compose

# Specific to this test run, so that several runs do not get in each other's way.
RUN_ID = os.environ.get("PYTEST_XDIST_TESTRUNUID", str(os.getpid()))[:8]


def pytest_sessionstart(session: pytest.Session) -> None:
    """Builds the image once from the current sources, before any worker starts."""
    if not hasattr(session.config, "workerinput") and not session.config.option.collectonly:
        compose("blcks-e2e-build", 0, "build", "node1", timeout=900)


@pytest.hookimpl(wrapper=True)
def pytest_runtest_makereport(item: pytest.Item):
    report = yield
    if report.when == "call" and report.failed and "cluster" in item.funcargs:
        report.sections.append(("Container logs", item.funcargs["cluster"].logs()))
    return report


@pytest.fixture
def cluster(worker_id: str) -> Iterator[Cluster]:
    worker = 0 if worker_id == "master" else int(worker_id.removeprefix("gw"))
    cluster = Cluster(f"blcks-e2e-{RUN_ID}-{worker}", 100 + worker)
    try:
        yield cluster
    finally:
        compose(cluster.project, cluster.network, "down", "--volumes", "--timeout", "2")
