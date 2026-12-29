package ovh.fahrenheit.commandkit.spring.openapi;

import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import ovh.fahrenheit.commandkit.core.CommandGateway;
import ovh.fahrenheit.commandkit.spring.CommandTypeRegistry;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Optional standalone OpenAPI document for the configured command endpoint. */
@RestController
public final class CommandOpenApiController {

    private final JsonNode document;

    public CommandOpenApiController(ObjectMapper mapper, CommandTypeRegistry registry, CommandGateway gateway,
                                    String path) {
        this(mapper, registry, gateway, path, false);
    }

    public CommandOpenApiController(ObjectMapper mapper, CommandTypeRegistry registry, CommandGateway gateway,
                                    String path, boolean validationDetails) {
        document = new CommandOpenApi(mapper, gateway.idempotencyPolicy()).generate(registry, path, validationDetails);
    }

    @GetMapping(value = "${commandkit.web.path:/api/commands}/openapi.json", produces = MediaType.APPLICATION_JSON_VALUE)
    public JsonNode document() {
        return document.deepCopy();
    }
}
