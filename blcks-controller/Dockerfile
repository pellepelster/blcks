# The controller image: the Spring Boot application, and the Ansible runtime it
# execs to provision the machines a service runs on.
#
# The Ansible runtime is part of the image because `Ansible.runPlaybook`
# (blcks-ansible) starts `ansible-playbook` as a subprocess. On a developer
# machine that subprocess finds the developer's own Ansible, so an image without
# one only fails in a deployed environment.
# The base is the project's own image (blcks-base-image), not a vendor JRE image: it
# carries the JRE and the unprivileged account every container in a deployed
# environment runs as. `mise dev:controller:build` builds it first.
ARG BASE_IMAGE=blcks-base:latest

FROM ${BASE_IMAGE}

# ansible-core, not the `ansible` package: that one carries every community
# collection, where the roles here use three of them.
#
# Pinned, and held below 2.19: the roles are written and tested against the
# templating behaviour of the releases before it. Moving the pin is its own
# change, verified against the role tests in blcks-ansible.
ARG ANSIBLE_CORE_VERSION=2.18.19

USER root

# openssh-client is what Ansible reaches a machine with, python3 what Ansible
# itself runs on. The machines it provisions run their own interpreter, which the
# inventory names (`ansible_python_interpreter`).
RUN apt-get update \
    && apt-get install --no-install-recommends --yes \
        openssh-client python3 python3-venv unzip \
    && rm -rf /var/lib/apt/lists/*

# In an environment of its own rather than in Debian's python: the pinned version
# is this image's choice, and it must not depend on what Debian ships.
RUN python3 -m venv /opt/ansible \
    && /opt/ansible/bin/pip install --no-cache-dir --disable-pip-version-check \
        "ansible-core==${ANSIBLE_CORE_VERSION}"
ENV PATH=/opt/ansible/bin:${PATH}

# The collections the roles use outside `ansible.builtin`, in Ansible's own system
# path. The collection with the roles themselves is not installed here: it travels
# in the application jar, and `Ansible.runPlaybook` unpacks it and names both paths
# in ANSIBLE_COLLECTIONS_PATH.
COPY requirements.yml /tmp/requirements.yml
RUN ansible-galaxy collection install \
        --requirements-file /tmp/requirements.yml \
        --collections-path /usr/share/ansible/collections \
    && rm /tmp/requirements.yml

# Ansible writes its own working files below the home directory of the account it
# runs as (control sockets, temporary files). Stated rather than left to the
# runtime, which falls back to `/` when it does not read the passwd entry.
ENV HOME=/home/blcks

# The application, as the distribution `distZip` produces: the start script in `bin/`
# and the runtime jars in `lib/`.
#
# The archive is mounted rather than copied, because a `COPY` would keep it in a layer
# of its own beside the files unpacked from it - the same hundred megabytes twice.
RUN --mount=type=bind,source=dist.zip,target=/tmp/dist.zip \
    unzip -q /tmp/dist.zip -d /tmp \
    && mv /tmp/dist /app

EXPOSE 8080

# The account from the base image. A quadlet unit sets `User=` as well, so the
# container is unprivileged even when the image does not say so.
USER 10000:10000

ENTRYPOINT ["/app/bin/blcks-controller"]
