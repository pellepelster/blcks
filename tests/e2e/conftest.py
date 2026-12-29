import os
from collections.abc import Iterator
from pathlib import Path

import pytest
from playwright.sync_api import Browser, sync_playwright

from cluster import Cluster, compose
from web_app import ADMIN, MAIL_PASSWORD, Setup

# Specific to this test run, so that several runs do not get in each other's way.
RUN_ID = os.environ.get("PYTEST_XDIST_TESTRUNUID", str(os.getpid()))[:8]

# Needs an emulator and an app, so only `mise run android:e2e` runs it.
collect_ignore = [] if "BLCKS_ANDROID_APK" in os.environ else ["test_android.py"]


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
