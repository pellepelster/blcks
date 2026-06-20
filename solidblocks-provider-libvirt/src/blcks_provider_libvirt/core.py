"""Libvirt domain lifecycle: create an SSH-reachable VM and destroy it again."""

from __future__ import annotations

import socket
import subprocess
import time
from dataclasses import dataclass
from pathlib import Path

import libvirt
from jinja2 import Environment, FileSystemLoader, select_autoescape

from . import cloudinit, images

_TEMPLATES = Path(__file__).parent / "templates"
_env = Environment(loader=FileSystemLoader(_TEMPLATES), autoescape=select_autoescape())

# Grace period after triggering a reboot before we start polling ssh again, so a
# still-open pre-reboot ssh port is not mistaken for the VM having come back.
_REBOOT_SETTLE_SECONDS = 5


class VmError(RuntimeError):
    """Raised for any expected, user-facing provisioning failure."""


@dataclass
class VmSpec:
    name: str
    vcpus: int
    memory_gib: int
    disk_gib: int
    ssh_key: str
    image: str = images.DEFAULT_IMAGE
    user: str = images.DEFAULT_USER
    network: str = "default"
    images_dir: Path = Path("/var/lib/libvirt/images")


@dataclass
class VmResult:
    name: str
    ip: str
    user: str


def connect(uri: str) -> libvirt.virConnect:
    try:
        conn = libvirt.open(uri)
    except libvirt.libvirtError as exc:
        raise VmError(f"could not connect to libvirt at '{uri}': {exc}") from exc
    if conn is None:
        raise VmError(f"could not connect to libvirt at '{uri}'")
    return conn


def _overlay_path(spec: VmSpec) -> Path:
    return spec.images_dir / f"{spec.name}.qcow2"


def _seed_path(spec: VmSpec) -> Path:
    return spec.images_dir / f"{spec.name}-seed.iso"


def create_vm(conn: libvirt.virConnect, spec: VmSpec, *, ssh_timeout: int = 180) -> VmResult:
    if _domain_exists(conn, spec.name):
        raise VmError(f"a domain named '{spec.name}' already exists")

    spec.images_dir.mkdir(parents=True, exist_ok=True)
    base = images.ensure_base_image(spec.image, spec.images_dir)

    overlay = _overlay_path(spec)
    seed = _seed_path(spec)
    domain: libvirt.virDomain | None = None
    try:
        _create_overlay(base, overlay, spec.disk_gib)
        cloudinit.build_seed_iso(spec.name, spec.user, spec.ssh_key, seed)

        xml = _env.get_template("domain.xml.j2").render(
            name=spec.name,
            memory_mib=spec.memory_gib * 1024,
            vcpus=spec.vcpus,
            disk_path=str(overlay),
            seed_path=str(seed),
            network=spec.network,
        )
        domain = conn.defineXML(xml)
        domain.create()

        ip = _wait_for_ip(domain, timeout=ssh_timeout)
        _wait_for_ssh(ip, timeout=ssh_timeout)
        return VmResult(name=spec.name, ip=ip, user=spec.user)
    except BaseException:
        # Roll back so a failed run leaves nothing half-created behind.
        _safe_cleanup(domain, overlay, seed)
        raise


def destroy_vm(conn: libvirt.virConnect, name: str, *, keep_storage: bool = False) -> None:
    try:
        domain = conn.lookupByName(name)
    except libvirt.libvirtError as exc:
        raise VmError(f"no domain named '{name}'") from exc

    sources = _disk_sources(domain)
    if domain.isActive():
        domain.destroy()
    domain.undefine()

    if not keep_storage:
        for source in sources:
            # Never delete a shared base image: only the per-VM overlay/seed live
            # directly in the images dir and carry the VM name.
            if source.name in (f"{name}.qcow2", f"{name}-seed.iso"):
                source.unlink(missing_ok=True)


def reboot_vm(conn: libvirt.virConnect, name: str, *, wait: bool = True, ssh_timeout: int = 180) -> str | None:
    try:
        domain = conn.lookupByName(name)
    except libvirt.libvirtError as exc:
        raise VmError(f"no domain named '{name}'") from exc

    if not domain.isActive():
        raise VmError(f"domain '{name}' is not running")

    try:
        domain.reboot(0)
    except libvirt.libvirtError as exc:
        raise VmError(f"could not reboot domain '{name}': {exc}") from exc

    if not wait:
        return None

    # An in-guest ACPI reboot keeps the domain in the 'running' state, so give it
    # a moment to actually go down before a reachable ssh counts as "back up".
    time.sleep(_REBOOT_SETTLE_SECONDS)
    ip = _wait_for_ip(domain, timeout=ssh_timeout)
    _wait_for_ssh(ip, timeout=ssh_timeout)
    return ip


def list_vm_names(conn: libvirt.virConnect) -> list[str]:
    return [domain.name() for domain in conn.listAllDomains()]


def destroy_all_vms(conn: libvirt.virConnect, *, keep_storage: bool = False) -> list[str]:
    names = list_vm_names(conn)
    for name in names:
        destroy_vm(conn, name, keep_storage=keep_storage)
    return names


def _domain_exists(conn: libvirt.virConnect, name: str) -> bool:
    try:
        conn.lookupByName(name)
        return True
    except libvirt.libvirtError:
        return False


def _create_overlay(base: Path, overlay: Path, disk_gib: int) -> None:
    subprocess.run(
        [
            "qemu-img",
            "create",
            "-f",
            "qcow2",
            "-F",
            "qcow2",
            "-b",
            str(base),
            str(overlay),
            f"{disk_gib}G",
        ],
        check=True,
        capture_output=True,
        text=True,
    )


def _disk_sources(domain: libvirt.virDomain) -> list[Path]:
    import xml.etree.ElementTree as ET

    root = ET.fromstring(domain.XMLDesc())
    sources: list[Path] = []
    for disk in root.findall("./devices/disk"):
        source = disk.find("source")
        if source is not None and source.get("file"):
            sources.append(Path(source.get("file")))
    return sources


def _wait_for_ip(domain: libvirt.virDomain, *, timeout: int) -> str:
    deadline = time.monotonic() + timeout
    while time.monotonic() < deadline:
        ip = _lookup_ip(domain)
        if ip:
            return ip
        time.sleep(2)
    raise VmError("timed out waiting for the VM to obtain an IP address")


def _lookup_ip(domain: libvirt.virDomain) -> str | None:
    try:
        ifaces = domain.interfaceAddresses(libvirt.VIR_DOMAIN_INTERFACE_ADDRESSES_SRC_LEASE, 0)
    except libvirt.libvirtError:
        return None
    for iface in ifaces.values():
        for addr in iface.get("addrs") or []:
            if addr.get("type") == libvirt.VIR_IP_ADDR_TYPE_IPV4:
                return addr["addr"]
    return None


def _wait_for_ssh(ip: str, *, timeout: int, port: int = 22) -> None:
    deadline = time.monotonic() + timeout
    while time.monotonic() < deadline:
        try:
            with socket.create_connection((ip, port), timeout=5):
                return
        except OSError:
            time.sleep(2)
    raise VmError(f"timed out waiting for ssh on {ip}:{port}")


def _safe_cleanup(domain: libvirt.virDomain | None, overlay: Path, seed: Path) -> None:
    if domain is not None:
        try:
            if domain.isActive():
                domain.destroy()
            domain.undefine()
        except libvirt.libvirtError:
            pass
    overlay.unlink(missing_ok=True)
    seed.unlink(missing_ok=True)
