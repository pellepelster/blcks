"""Resolution and caching of the base cloud images VMs are created from."""

from __future__ import annotations

import os
import urllib.request
from pathlib import Path

# Known base images by short name. The default user is the distro's cloud-init
# user, which cloud-init also accepts as an additional user in our seed.
IMAGES: dict[str, str] = {
    "debian-12": "https://cloud.debian.org/images/cloud/bookworm/latest/debian-12-genericcloud-amd64.qcow2",
    "debian-13": "https://cloud.debian.org/images/cloud/trixie/latest/debian-13-genericcloud-amd64.qcow2",
}

DEFAULT_IMAGE = "debian-12"
DEFAULT_USER = "debian"


def ensure_base_image(image: str, images_dir: Path) -> Path:
    """Return a local path to the base image, downloading it once if needed.

    ``image`` may be a known short name (see :data:`IMAGES`), an http(s) URL, or a
    path to an existing local qcow2.
    """
    local = Path(image).expanduser()
    if local.is_file():
        return local

    if image in IMAGES:
        url = IMAGES[image]
    elif image.startswith(("http://", "https://")):
        url = image
    else:
        raise ValueError(
            f"unknown image '{image}': use a known name ({', '.join(IMAGES)}), a URL, or a local qcow2 path"
        )

    base_dir = images_dir / "base"
    base_dir.mkdir(parents=True, exist_ok=True)
    dest = base_dir / url.rsplit("/", 1)[-1]
    if dest.is_file():
        return dest

    tmp = dest.with_suffix(dest.suffix + ".tmp")
    urllib.request.urlretrieve(url, tmp)  # noqa: S310 - URL is from a known/trusted set
    os.replace(tmp, dest)
    return dest
