#!/usr/bin/env python3
"""Seed the local VictoriaLogs with synthetic caddy access logs for one page.

The metrics tab can ask for 30 days, which real local traffic will never produce, so
this writes a shaped history instead: a diurnal request curve with a realistic status
mix, in the same record shape the vector role ships (see
solidblocks-ansible/ansible_collections/blcks/cloud/roles/vector/templates/vector.yaml.j2).
"""

import argparse
import json
import math
import random
import urllib.parse
import urllib.request
from datetime import datetime, timedelta, timezone

# roughly what a small static site serves; the tail exists so the tooltip and the
# 4xx/5xx series have something to show
STATUS_MIX = [("200", 0.90), ("304", 0.04), ("301", 0.02), ("404", 0.03), ("500", 0.01)]

PATHS = ["/", "/index.html", "/about/", "/posts/hello-world/", "/assets/site.css", "/favicon.ico"]


def pick_status() -> str:
    roll = random.random()
    cumulative = 0.0
    for status, share in STATUS_MIX:
        cumulative += share
        if roll < cumulative:
            return status
    return STATUS_MIX[0][0]


def records(args) -> list[str]:
    now = datetime.now(timezone.utc).replace(minute=0, second=0, microsecond=0)
    start = now - timedelta(days=args.days)
    out = []

    hour = start
    while hour <= now:
        # a day/night curve so the columns are not a flat block
        shape = 0.5 + 0.5 * math.sin((hour.hour - 8) / 24 * 2 * math.pi)
        count = max(0, int(random.gauss(args.per_hour * shape, args.per_hour * 0.15)))

        for _ in range(count):
            at = hour + timedelta(seconds=random.randint(0, 3599))
            status = pick_status()
            path = random.choice(PATHS)
            record = {
                "time": at.isoformat().replace("+00:00", "Z"),
                "message": f"GET {args.host} {path} {status}",
                "tenant_resource_id": args.tenant_resource_id,
                "service_resource_id": args.service_resource_id,
                "tenant_name": args.tenant,
                "service_name": args.service,
                "status": status,
                "request.method": "GET",
                "request.host": args.host,
                "request.uri": path,
                "duration": round(random.uniform(0.0005, 0.25), 6),
                "size": random.randint(180, 24000),
            }
            out.append(json.dumps(record))

        hour += timedelta(hours=1)

    return out


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("service_resource_id", help="resource id of the page (services.resource_id)")
    parser.add_argument("tenant_resource_id", nargs="?", default="tenant000001")
    parser.add_argument("--url", default="http://localhost:9428")
    parser.add_argument("--days", type=int, default=31)
    parser.add_argument("--per-hour", type=int, default=40)
    parser.add_argument("--tenant", default="tenant1")
    parser.add_argument("--service", default="blog")
    parser.add_argument("--host", default="blog.tenant1.blcks.local")
    args = parser.parse_args()

    lines = records(args)

    query = urllib.parse.urlencode(
        {
            "_stream_fields": "tenant_resource_id,environment_resource_id,service_resource_id,scope",
            "_time_field": "time",
            "_msg_field": "message",
        }
    )
    request = urllib.request.Request(
        f"{args.url}/insert/jsonline?{query}",
        data="\n".join(lines).encode(),
        headers={"Content-Type": "application/stream+json"},
        method="POST",
    )
    with urllib.request.urlopen(request) as response:
        response.read()

    print(
        f"seeded {len(lines)} records over {args.days} days "
        f"for service_resource_id={args.service_resource_id} into {args.url}"
    )


if __name__ == "__main__":
    main()
