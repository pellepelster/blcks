"""An Android emulator that only exists during the tests.

It has its own directory, its own port and its own server of adb, so it does not touch other emulators or
phones of this machine.
"""

import os
import subprocess
from pathlib import Path

import adbutils
import uiautomator2

from cluster import eventually, run

SDK = Path(os.environ.get("ANDROID_HOME", Path.home() / "Android/Sdk"))
IMAGE = "system-images;android-36;google_apis;x86_64"
NAME = "blcks-e2e"
#: The emulator also uses the next one. Android Studio starts at 5554.
PORT = 5640
#: This machine, as the emulator sees it.
HOST = "10.0.2.2"


class Emulator:
    def __init__(self, directory: Path, adb_port: int):
        self.directory = directory
        self.serial = f"emulator-{PORT}"
        self.adb_port = adb_port
        os.environ["ANDROID_ADB_SERVER_PORT"] = str(adb_port)
        os.environ["ANDROID_AVD_HOME"] = str(directory)
        os.environ["ANDROID_HOME"] = str(SDK)
        self.process: subprocess.Popen | None = None

    def start(self) -> None:
        manager = SDK / "cmdline-tools/latest/bin/avdmanager"
        options = ["--name", NAME, "--package", IMAGE, "--device", "pixel_7"]
        run(manager, "create", "avd", *options, input="no\n")
        self.adb("start-server", device=False)
        command = [SDK / "emulator/emulator", "-avd", NAME, "-port", PORT]
        command += ["-no-window", "-no-audio", "-no-boot-anim", "-no-snapshot", "-no-metrics"]
        command += ["-gpu", "swiftshader_indirect", "-memory", 3072]
        with (self.directory / "emulator.log").open("w") as log:
            self.process = subprocess.Popen([str(part) for part in command], stdout=log, stderr=log)
        eventually(self._assert_booted, timeout=240)

    def _assert_booted(self) -> None:
        if self.process.poll() is not None:
            raise RuntimeError((self.directory / "emulator.log").read_text())
        booted = self.adb("shell", "getprop", "sys.boot_completed", check=False)
        assert booted.stdout.strip() == "1"

    def adb(self, *arguments: object, device: bool = True, check: bool = True):
        serial = ["-s", self.serial] if device else []
        return run(SDK / "platform-tools/adb", *serial, *arguments, check=check)

    def connect(self) -> uiautomator2.Device:
        device = uiautomator2.connect(adbutils.AdbClient("127.0.0.1", self.adb_port).device(self.serial))
        device.implicitly_wait(20)
        return device

    def stop(self) -> None:
        if self.process and self.process.poll() is None:
            self.process.terminate()
            try:
                self.process.wait(30)
            except subprocess.TimeoutExpired:
                self.process.kill()
                self.process.wait()
        self.adb("kill-server", device=False, check=False)
