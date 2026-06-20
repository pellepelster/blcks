# solidblocks-provider-libvirt

A small Python CLI that creates SSH-reachable VMs with libvirt/KVM, primarily for
testing the `cloud.blcks` Ansible roles against real Debian systems.

It boots a Debian cloud image, injects an SSH key via cloud-init, waits until ssh
is reachable, and prints the connection details.

## Install

This is a [uv](https://docs.astral.sh/uv/) project; `uv` is provided by `mise`
(run `mise install` / activate mise in your shell). From this directory:

```sh
uv sync   # creates .venv and installs the locked dependencies
```

The console command is `blcks-libvirt` (also runnable as `python -m blcks_provider_libvirt`).

## Usage

Run via `uv run` (or `mise run libvirt -- …` from the repo root):

```sh
uv run blcks-libvirt vm create --name test1 --cpu 2 --memory 4 --disk 10 --ssh-key ~/.ssh/id_ed25519.pub
uv run blcks-libvirt vm reboot test1   # reboot and wait until ssh is back
uv run blcks-libvirt vm destroy test1
uv run blcks-libvirt vm destroy-all   # stop and undefine every VM
```

`--name`, `--cpu`, `--memory`, `--disk` and `--ssh-key` are required on `create`.
`--memory` and `--disk` are in GiB. `--ssh-key` accepts a public-key file or an
inline `ssh-...` key. Other options: `--image` (a known name such as
`debian-12`/`debian-13`, a URL, or a local qcow2), `--user`, `--network`,
`--images-dir`, `--connect`, `--json`.

`vm reboot` waits until ssh is reachable again by default; pass `--no-wait` to
just trigger the reboot and return.

`vm destroy-all` prompts for confirmation; pass `--yes` to skip it and
`--keep-storage` to leave the overlay disks and seeds in place.

## Prerequisites

On Ubuntu, `mise run libvirt:bootstrap` installs all of the below and runs `uv sync`
(log out and back in afterwards so the new group membership takes effect). The manual
list:

- A host with KVM plus `qemu-system-x86`, `libvirt-daemon-system` and `qemu-utils`
  (for `qemu-img`); the libvirt `default` NAT network active.
- Your user in the `libvirt` and `kvm` groups.
- Python build deps for the `libvirt-python` wheel (`libvirt-dev`, `pkg-config`),
  or install the distro package `python3-libvirt` instead.

### Storage permissions (qemu:///system)

`--images-dir` defaults to `/var/lib/libvirt/images` so the system QEMU process can
read the overlay and seed images. Make it writable for your user once, e.g.:

```sh
sudo install -d -o "$USER" -g libvirt /var/lib/libvirt/images
```

Alternatively point `--images-dir` somewhere QEMU can access. Avoid paths under a
restrictive `$HOME` (mode `0700`), which the QEMU user cannot traverse.
