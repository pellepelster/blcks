"""Typer CLI: ``blcks-libvirt vm create`` / ``blcks-libvirt vm destroy``."""

from __future__ import annotations

import json
from pathlib import Path

import typer

from . import core, images

app = typer.Typer(no_args_is_help=True, help="Manage libvirt VMs for blcks.")
vm_app = typer.Typer(no_args_is_help=True, help="Create and destroy VMs.")
app.add_typer(vm_app, name="vm")


def _resolve_ssh_key(value: str) -> str:
    path = Path(value).expanduser()
    if path.is_file():
        return path.read_text().strip()
    if value.startswith("ssh-"):
        return value.strip()
    raise typer.BadParameter(f"--ssh-key must be a public key file or an inline key, got '{value}'")


@vm_app.command("create")
def create(
    cpu: int = typer.Option(..., "--cpu", min=1, help="Number of vCPUs."),
    memory: int = typer.Option(..., "--memory", min=1, help="Memory in GiB."),
    disk: int = typer.Option(..., "--disk", min=1, help="Disk size in GiB."),
    ssh_key: str = typer.Option(..., "--ssh-key", help="Path to an SSH public key file, or an inline key."),
    name: str = typer.Option(..., "--name", help="VM name."),
    image: str = typer.Option(images.DEFAULT_IMAGE, "--image", help="Base image: a known name, URL, or local qcow2."),
    user: str = typer.Option(images.DEFAULT_USER, "--user", help="Login user created on the VM."),
    network: str = typer.Option("default", "--network", help="libvirt network to attach to."),
    images_dir: Path = typer.Option(
        Path("/var/lib/libvirt/images"), "--images-dir", help="Directory for base images, overlays and seeds."
    ),
    connect: str = typer.Option("qemu:///system", "--connect", help="libvirt connection URI."),
    json_output: bool = typer.Option(False, "--json", help="Emit the result as JSON."),
) -> None:
    """Create an SSH-reachable VM and wait until ssh is up."""
    spec = core.VmSpec(
        name=name,
        vcpus=cpu,
        memory_gib=memory,
        disk_gib=disk,
        ssh_key=_resolve_ssh_key(ssh_key),
        image=image,
        user=user,
        network=network,
        images_dir=images_dir,
    )

    conn = core.connect(connect)
    try:
        result = core.create_vm(conn, spec)
    except core.VmError as exc:
        _fail(str(exc))
        raise typer.Exit(code=1) from exc
    finally:
        conn.close()

    if json_output:
        typer.echo(json.dumps({"name": result.name, "ip": result.ip, "user": result.user}))
    else:
        typer.secho(f"VM '{result.name}' is ready at {result.ip}", fg=typer.colors.GREEN)
        typer.echo(f"  ssh {result.user}@{result.ip}")


@vm_app.command("destroy")
def destroy(
    name: str = typer.Argument(..., help="Name of the VM to destroy."),
    keep_storage: bool = typer.Option(False, "--keep-storage", help="Keep the overlay disk and seed image."),
    connect: str = typer.Option("qemu:///system", "--connect", help="libvirt connection URI."),
) -> None:
    """Stop and undefine a VM and remove its overlay disk and seed."""
    conn = core.connect(connect)
    try:
        core.destroy_vm(conn, name, keep_storage=keep_storage)
    except core.VmError as exc:
        _fail(str(exc))
        raise typer.Exit(code=1) from exc
    finally:
        conn.close()
    typer.secho(f"VM '{name}' destroyed", fg=typer.colors.GREEN)


@vm_app.command("reboot")
def reboot(
    name: str = typer.Argument(..., help="Name of the VM to reboot."),
    wait: bool = typer.Option(True, "--wait/--no-wait", help="Wait until ssh is reachable again."),
    connect: str = typer.Option("qemu:///system", "--connect", help="libvirt connection URI."),
    json_output: bool = typer.Option(False, "--json", help="Emit the result as JSON."),
) -> None:
    """Reboot a VM and (by default) wait until ssh is reachable again."""
    conn = core.connect(connect)
    try:
        ip = core.reboot_vm(conn, name, wait=wait)
    except core.VmError as exc:
        _fail(str(exc))
        raise typer.Exit(code=1) from exc
    finally:
        conn.close()

    if json_output:
        typer.echo(json.dumps({"name": name, "ip": ip}))
    elif ip:
        typer.secho(f"VM '{name}' rebooted, reachable at {ip}", fg=typer.colors.GREEN)
    else:
        typer.secho(f"VM '{name}' reboot triggered", fg=typer.colors.GREEN)


@vm_app.command("destroy-all")
def destroy_all(
    keep_storage: bool = typer.Option(False, "--keep-storage", help="Keep the overlay disks and seed images."),
    yes: bool = typer.Option(False, "--yes", "-y", help="Destroy without prompting for confirmation."),
    connect: str = typer.Option("qemu:///system", "--connect", help="libvirt connection URI."),
) -> None:
    """Stop and undefine every VM and remove their overlay disks and seeds."""
    conn = core.connect(connect)
    try:
        names = core.list_vm_names(conn)
        if not names:
            typer.echo("no VMs to destroy")
            return
        if not yes:
            typer.confirm(f"destroy {len(names)} VM(s): {', '.join(names)}?", abort=True)
        core.destroy_all_vms(conn, keep_storage=keep_storage)
    except core.VmError as exc:
        _fail(str(exc))
        raise typer.Exit(code=1) from exc
    finally:
        conn.close()
    for name in names:
        typer.secho(f"VM '{name}' destroyed", fg=typer.colors.GREEN)


def _fail(message: str) -> None:
    typer.secho(f"error: {message}", fg=typer.colors.RED, err=True)


def main() -> None:
    app()


if __name__ == "__main__":
    main()
