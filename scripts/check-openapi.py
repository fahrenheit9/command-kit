"""Validate the generated OpenAPI document and synthetic MockMvc exchanges."""

import json
from pathlib import Path

from jsonschema import Draft202012Validator, FormatChecker
from openapi_spec_validator import validate

fixture = json.loads(Path("writ-spring-boot-starter/target/openapi-fixture.json").read_text())
document = fixture["document"]
validate(document)
operation = document["paths"]["/custom/commands"]["post"]
request_schema = operation["requestBody"]["content"]["application/json"]["schema"]


def validator(schema):
    # Keep local component references anchored to the document root.
    return Draft202012Validator(
        {"components": document["components"], **schema}, format_checker=FormatChecker()
    )


for sample in fixture["samples"]:
    status = sample["status"]
    request = sample["request"]
    response = operation["responses"][str(status)]
    if status == 400:
        assert not validator(request_schema).is_valid(request)
    else:
        validator(request_schema).validate(request)

    if status < 300:
        reference = request_schema["discriminator"]["mapping"][request["type"]]
        contract = document["components"]["schemas"][reference.split("/")[-1]]
        validator(contract).validate(request)
        assert contract["x-success-status"] == status
        for name, value in sample["headers"].items():
            schema = response["headers"][name]["schema"]
            validator(schema).validate(json.loads(value) if name == "Idempotency-Replayed" else value)

    if status == 204:
        assert "content" not in response and "body" not in sample
        continue

    body = sample["body"]
    validator(response["content"][sample["media"]]["schema"]).validate(body)
    if status == 200:
        validator({"$ref": contract["x-result-schema"]}).validate(body)
    else:
        assert sample["media"] == "application/problem+json"
        assert body["status"] == status

print("Validated OpenAPI and", len(fixture["samples"]), "MVC exchanges")
