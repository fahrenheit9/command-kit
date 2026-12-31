package ovh.fahrenheit.commandkit.spring.openapi;

import org.springframework.http.HttpStatus;
import ovh.fahrenheit.commandkit.core.Command;
import ovh.fahrenheit.commandkit.core.IdempotencyPolicy;
import ovh.fahrenheit.commandkit.spring.CommandTypeRegistry;
import ovh.fahrenheit.commandkit.spring.internal.CommandHttpResult;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;

/** Builds one operation with a discriminated envelope per canonical registration. */
final class CommandOpenApi {

    private static final String SCHEMAS = "#/components/schemas/";

    private final ObjectMapper mapper;

    private final IdempotencyPolicy policy;

    CommandOpenApi(ObjectMapper mapper, IdempotencyPolicy policy) {
        this.mapper = mapper;
        this.policy = policy;
    }

    ObjectNode generate(CommandTypeRegistry registry, String path) {
        return generate(registry, path, false);
    }

    ObjectNode generate(CommandTypeRegistry registry, String path, boolean validationDetails) {
        var document = mapper.createObjectNode().put("openapi", "3.1.0");
        document.putObject("info").put("title", "Command API").put("version", "1");
        var paths = document.putObject("paths");
        if (registry.registrations().isEmpty()) {
            return document;
        }

        var components = document.putObject("components").putObject("schemas");
        var schemas = new CommandJsonSchemas(mapper, components);
        var post = paths.putObject(path).putObject("post").put("operationId", "submitCommand");
        var correlation = post.putArray("parameters").addObject().put("in", "header").put("name", "Correlation-Id");
        correlation.putObject("schema").put("type", "string").put("format", "uuid");
        var request = post.putObject("requestBody").put("required", true)
                .putObject("content").putObject("application/json").putObject("schema");
        var choices = request.putArray("oneOf");
        var mapping = request.putObject("discriminator").put("propertyName", "type").putObject("mapping");
        var responses = post.putObject("responses");
        var results = mapper.createArrayNode();
        var registrations = registry.registrations();
        var namesByCommand = new TreeMap<String, List<String>>();
        registrations.forEach((name, registration) -> namesByCommand
                .computeIfAbsent(registration.canonicalName(), ignored -> new ArrayList<>()).add(name));

        for (var entry : namesByCommand.entrySet()) {
            var registration = registrations.get(entry.getKey());
            var names = entry.getValue();
            names.sort(String::compareTo);

            // Public names may contain JSON pointer delimiters. Never derive identifiers from Java classes.
            var id = choices.size() + 1;
            var ref = SCHEMAS + "Command" + id;
            choices.addObject().put("$ref", ref);
            var command = mapper.constructType(registration.commandClass());
            var envelope = components.putObject("Command" + id);
            var properties = envelopeProperties(envelope);
            var types = properties.putObject("type").put("type", "string").putArray("enum");
            for (var name : names) {
                types.add(name);
                mapping.put(name, ref);
            }
            properties.set("data", schemas.input(command));

            var result = command.findSuperType(Command.class).containedTypeOrUnknown(0);
            var status = CommandHttpResult.status(result.getRawClass());
            envelope.put("x-success-status", status.value());
            if (status == HttpStatus.NO_CONTENT) {
                success(responses, status);
            } else {
                var resultRef = SCHEMAS + "Result" + id;
                envelope.put("x-result-schema", resultRef);
                components.set("Result" + id, schemas.output(result));
                results.addObject().put("$ref", resultRef);
            }
        }

        if (!results.isEmpty()) {
            success(responses, HttpStatus.OK).putObject("content").putObject("application/json")
                    .putObject("schema").set("anyOf", results);
        }

        problems(components, responses, validationDetails);
        return document;
    }

    ////////////////////
    // HELPER METHODS
    ////////////////////

    private ObjectNode envelopeProperties(ObjectNode envelope) {
        envelope.put("type", "object").put("additionalProperties", false);
        var required = envelope.putArray("required").add("type").add("data");
        var properties = envelope.putObject("properties");
        if (policy != IdempotencyPolicy.DISABLED) {
            properties.putObject("idempotencyId").put("type", "string").put("format", "uuid")
                    .put("description", "Reuse only for retries of the same command and input.");
        }
        if (policy == IdempotencyPolicy.REQUIRED) {
            required.add("idempotencyId");
        }

        return properties;
    }

    private ObjectNode success(ObjectNode responses, HttpStatus status) {
        var response = responses.putObject(Integer.toString(status.value())).put("description", status.getReasonPhrase());
        var headers = response.putObject("headers");
        for (var name : List.of("Command-Id", "Correlation-Id")) {
            headers.putObject(name).put("required", true).putObject("schema").put("type", "string").put("format", "uuid");
        }
        headers.putObject("Idempotency-Replayed").put("required", true).putObject("schema").put("type", "boolean");
        return response;
    }

    private void problems(ObjectNode components, ObjectNode responses, boolean validationDetails) {
        var problem = components.putObject("Problem").put("type", "object");
        var fields = problem.putObject("properties");
        fields.putObject("status").put("type", "integer");
        for (var name : List.of("type", "title", "detail", "instance")) {
            fields.putObject(name).put("type", "string");
        }
        for (var code : List.of(400, 401, 403, 409, 500)) {
            var schema = responses.putObject(code.toString()).put("description", HttpStatus.valueOf(code).getReasonPhrase())
                    .putObject("content").putObject("application/problem+json")
                    .putObject("schema").put("$ref", SCHEMAS + "Problem");
            if (code == 400 && validationDetails) {
                var extensions = schema.putObject("properties");
                extensions.putObject("code").put("type", "string");
                var item = extensions.putObject("errors").put("type", "array").putObject("items").put("type", "object");
                item.putArray("required").add("field").add("code");
                var error = item.putObject("properties");
                error.putObject("field").put("type", "string");
                error.putObject("code").put("type", "string");
            }
        }
    }
}
