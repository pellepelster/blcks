"""Checks responses of the API against its description, `openapi.json`."""

import json
import re
from pathlib import Path

from jsonschema import Draft202012Validator


def _only_described_properties(value: object) -> object:
    """Unknown properties are allowed by default, which would hide that some are missing."""
    if isinstance(value, list):
        return [_only_described_properties(part) for part in value]
    if not isinstance(value, dict):
        return value
    if "properties" in value and "oneOf" in value:
        # Each part only knows its own properties, so only all of them together can be checked.
        parts = [
            part | {"properties": _only_described_properties(part.get("properties", {}))}
            for part in value["oneOf"]
        ]
        properties = _only_described_properties(value["properties"])
        whole = {"properties": properties, "oneOf": parts, "unevaluatedProperties": False}
        return value | whole
    value = {key: _only_described_properties(part) for key, part in value.items()}
    if value.get("type") == "object" and "properties" in value:
        value.setdefault("additionalProperties", False)
    return value


OPENAPI = _only_described_properties(
    json.loads((Path(__file__).parents[2] / "openapi.json").read_text())
)


def error_codes(content: str) -> list[str]:
    return [error["code"] for error in json.loads(content)["errors"]]


def error_fields(content: str) -> list[str | None]:
    return [error.get("field") for error in json.loads(content)["errors"]]


def assert_described(method: str, path: str, status: int, content: str) -> None:
    """All statuses and all JSON contents have to be the described ones."""
    if not path.startswith("/v1/"):
        return
    templates = [template for template in OPENAPI["paths"] if _fits(template, path)]
    # Others can have a parameter where this one has a name.
    found = [OPENAPI["paths"][min(templates, key=lambda template: template.count("{"))]] if templates else []
    where = f"{method} {path}: {status} {content}"
    if not found:
        # The dummy user only exists in debug builds, everything else does not exist at all.
        assert status in (401, 404), where
        return
    [item] = found
    assert method.lower() in item, where
    responses = item[method.lower()]["responses"]
    assert str(status) in responses, f"the status is not described: {where}"
    described = responses[str(status)].get("content", {})
    if "application/json" in described:
        schema = described["application/json"]["schema"] | {"components": OPENAPI["components"]}
        errors = [
            f"{error.json_path}: {error.message}"
            for error in Draft202012Validator(schema).iter_errors(json.loads(content))
        ]
        assert not errors, f"{where}\n" + "\n".join(errors)
    elif not described:
        assert not content, f"the content is not described: {where}"


def _fits(template: str, path: str) -> bool:
    return re.fullmatch(re.sub(r"\{\w+\}", "[^/]+", template), path) is not None
