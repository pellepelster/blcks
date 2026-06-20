"""Builds the NoCloud cloud-init seed ISO that injects the SSH key."""

from __future__ import annotations

import io
from pathlib import Path

import pycdlib
from jinja2 import Environment, FileSystemLoader, select_autoescape

_TEMPLATES = Path(__file__).parent / "templates"
_env = Environment(loader=FileSystemLoader(_TEMPLATES), autoescape=select_autoescape())


def render_user_data(name: str, user: str, ssh_key: str) -> str:
    return _env.get_template("user-data.j2").render(name=name, user=user, ssh_key=ssh_key)


def build_seed_iso(name: str, user: str, ssh_key: str, out_path: Path) -> Path:
    """Write a NoCloud seed ISO (volume label ``cidata``) to ``out_path``.

    cloud-init's NoCloud datasource discovers the seed by the ``cidata`` filesystem
    label and reads files named ``user-data`` and ``meta-data`` from it.
    """
    user_data = render_user_data(name, user, ssh_key).encode()
    meta_data = f"instance-id: {name}\nlocal-hostname: {name}\n".encode()

    iso = pycdlib.PyCdlib()
    iso.new(interchange_level=3, joliet=3, rock_ridge="1.09", vol_ident="cidata")
    iso.add_fp(io.BytesIO(user_data), len(user_data), "/USERDATA.;1", rr_name="user-data", joliet_path="/user-data")
    iso.add_fp(io.BytesIO(meta_data), len(meta_data), "/METADATA.;1", rr_name="meta-data", joliet_path="/meta-data")
    iso.write(str(out_path))
    iso.close()
    return out_path
