"""Uses the grocery app in an emulator, against a real node and a real mail server.

What a screen does in detail is tested by the app itself, see `android/grocery/src/test`.
"""

import os
import tempfile
from collections.abc import Iterator
from pathlib import Path

import pytest
import uiautomator2

from cluster import ADMIN_TOKEN, eventually
from emulator import HOST, Emulator
from test_grocery import ANNA, Client, add_user, log_in
from web_app import Setup, free_ports

APP = "io.pelle.sak.grocery.debug"


@pytest.fixture(scope="session")
def emulator() -> Iterator[Emulator]:
    # Not a directory of pytest, which would keep more than 1 GB for each of the last runs.
    with tempfile.TemporaryDirectory(prefix="blcks-avd-", ignore_cleanup_errors=True) as directory:
        emulator = Emulator(Path(directory), free_ports(1)[0])
        try:
            emulator.start()
            emulator.adb("install", os.environ["BLCKS_ANDROID_APK"])
            yield emulator
        finally:
            emulator.stop()


@pytest.fixture
def phone(emulator: Emulator, tmp_path: Path) -> Iterator[uiautomator2.Device]:
    """Shows the app as after its installation."""
    emulator.adb("shell", "pm", "clear", APP)
    phone = emulator.connect()
    phone.app_start(APP)
    yield phone
    # Pytest keeps the directories of the last runs.
    phone.screenshot(str(tmp_path / "last-screen.png"))
    (tmp_path / "last-screen.xml").write_text(phone.dump_hierarchy())
    (tmp_path / "app.log").write_text(emulator.adb("logcat", "-d", "-t", "2000").stdout)
    phone.app_stop(APP)


def request_code(phone: uiautomator2.Device, setup: Setup, address: str) -> None:
    phone(resourceId="address").set_text(f"http://{HOST}:{setup.api}")
    phone(resourceId="connect").click()
    phone(resourceId="email").set_text(address)
    phone(resourceId="send-code").click()
    assert phone(resourceId="code-sent").wait()


def log_in_app(phone: uiautomator2.Device, setup: Setup, address: str) -> None:
    request_code(phone, setup, address)
    phone(resourceId="code").set_text(setup.code(address))
    phone(resourceId="sign-in-code").click()
    assert phone(resourceId="lists").wait()


def test_logs_in_with_the_code_of_an_email_and_adds_an_item(
    setup: Setup, phone: uiautomator2.Device
) -> None:
    setup.start(grocery=True)
    add_user(setup, ANNA)
    request_code(phone, setup, ANNA)
    code = setup.code(ANNA)
    phone(resourceId="code").set_text("0000-0000")
    phone(resourceId="sign-in-code").click()
    assert phone(text="The code is wrong or no longer valid.").wait()
    phone(resourceId="code").set_text(code)
    phone(resourceId="sign-in-code").click()
    assert phone(resourceId="lists").wait()

    anna = log_in(setup, ANNA)
    [own] = anna.grocery("GET", "lists")["items"]
    phone(resourceId=f"list-{own['id']}").click()
    phone(resourceId="item-name").set_text("Milk")
    phone.press("enter")

    def check() -> None:
        assert anna.items(own["id"]) == ["Milk"]

    eventually(check)
    [milk] = anna.grocery("GET", f"lists/{own['id']}/items")["items"]
    assert phone(resourceId=f"item-{milk['id']}").wait()


def test_security_1_the_app_stays_logged_in_until_the_user_is_signed_out(
    setup: Setup, phone: uiautomator2.Device
) -> None:
    setup.start(grocery=True)
    user = add_user(setup, ANNA)
    log_in_app(phone, setup, ANNA)
    anna = log_in(setup, ANNA)
    [own] = anna.grocery("GET", "lists")["items"]
    phone(resourceId=f"list-{own['id']}").click()
    assert phone(resourceId="item-name").wait()
    # It shows what others add without being asked.
    bread = {"listId": own["id"], "name": "Bread"}
    bread = anna.grocery("POST", "items", bread, 201)
    assert phone(resourceId=f"item-{bread['id']}").wait()

    phone.app_stop(APP)
    setup.restart()
    phone.app_start(APP)
    assert phone(resourceId=f"item-{bread['id']}").wait()

    admin = Client(setup, ADMIN_TOKEN)

    def sign_out() -> None:
        # There is no leader at first.
        assert admin.request("POST", f"/v1/users/admin/accounts/{user}/sign-out")[0] == 204

    eventually(sign_out)
    phone.app_stop(APP)
    phone.app_start(APP)
    assert phone(resourceId="email").wait()
    assert phone(text="Your session ended, please sign in again.").exists
