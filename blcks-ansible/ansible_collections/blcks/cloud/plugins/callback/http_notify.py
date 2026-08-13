# Posts one JSON event per play/task/host-result to an HTTP endpoint so an
# external system can follow an Ansible run step by step. Enabled via
# ANSIBLE_CALLBACKS_ENABLED=http_notify; target set via ANSIBLE_HTTP_NOTIFY_URL,
# optional auth token via ANSIBLE_HTTP_NOTIFY_TOKEN. Caller-supplied metadata
# (JSON object in ANSIBLE_HTTP_NOTIFY_META) is sent as the "meta" field of every
# posted body: {"meta": {...}, "event": {...}}.
from __future__ import annotations

import json
import os
import urllib.request

from ansible.plugins.callback import CallbackBase

DOCUMENTATION = """
    name: http_notify
    type: notification
    short_description: POST each play/task/result to an HTTP endpoint
    description:
        - Sends a JSON payload for every play start, task start and host result.
    options:
        url:
            description: Endpoint that receives the POSTed events.
            env:
                - name: ANSIBLE_HTTP_NOTIFY_URL
            default: http://localhost:8080/api/v1/ansible/events
            type: str
        token:
            description: Optional token sent in the Authorization header with the Ansible scheme.
            env:
                - name: ANSIBLE_HTTP_NOTIFY_TOKEN
            type: str
        meta:
            description: JSON object sent verbatim as the C(meta) field of every posted event.
            env:
                - name: ANSIBLE_HTTP_NOTIFY_META
            default: "{}"
            type: str
"""


class CallbackModule(CallbackBase):
    CALLBACK_VERSION = 2.0
    CALLBACK_TYPE = "notification"
    CALLBACK_NAME = "http_notify"
    CALLBACK_NEEDS_ENABLED = True

    def __init__(self):
        super().__init__()
        self.url = os.environ.get(
            "ANSIBLE_HTTP_NOTIFY_URL", "http://localhost:8080/api/v1/ansible/events"
        )
        self.token = os.environ.get("ANSIBLE_HTTP_NOTIFY_TOKEN")
        self.meta = json.loads(os.environ.get("ANSIBLE_HTTP_NOTIFY_META", "{}") or "{}")

    def _post(self, event, **data):
        payload = json.dumps(
            {"meta": self.meta, "event": {"event": event, **data}}, default=str
        ).encode("utf-8")
        headers = {"Content-Type": "application/json"}
        if self.token:
            headers["Authorization"] = "Ansible %s" % self.token
        request = urllib.request.Request(self.url, data=payload, headers=headers)
        try:
            urllib.request.urlopen(request, timeout=5).close()
        except Exception as error:  # never let notification failures break a run
            self._display.warning("http_notify: POST to %s failed: %s" % (self.url, error))

    def v2_playbook_on_play_start(self, play):
        self._post("play_start", play=play.get_name())

    def v2_playbook_on_task_start(self, task, is_conditional):
        self._post("task_start", task=task.get_name())

    def v2_runner_on_ok(self, result):
        self._post(
            "ok",
            host=result._host.get_name(),
            task=result._task.get_name(),
            changed=result._result.get("changed", False),
        )

    def v2_runner_on_failed(self, result, ignore_errors=False):
        self._post(
            "failed",
            host=result._host.get_name(),
            task=result._task.get_name(),
            ignore_errors=ignore_errors,
            msg=result._result.get("msg"),
        )

    def v2_runner_on_skipped(self, result):
        self._post(
            "skipped",
            host=result._host.get_name(),
            task=result._task.get_name(),
        )

    def v2_runner_on_unreachable(self, result):
        self._post(
            "unreachable",
            host=result._host.get_name(),
            task=result._task.get_name(),
            msg=result._result.get("msg"),
        )

    def v2_playbook_on_stats(self, stats):
        summary = {}
        for host in stats.processed.keys():
            summary[host] = stats.summarize(host)
        self._post("stats", hosts=summary)
