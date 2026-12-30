package ovh.fahrenheit.commandkit.spring.openapi;

import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.UriComponentsBuilder;
import ovh.fahrenheit.commandkit.core.CommandGateway;
import ovh.fahrenheit.commandkit.spring.CommandTypeRegistry;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/** Optional standalone OpenAPI document for the configured command endpoint. */
@RestController
public final class CommandOpenApiController {

    private final ObjectNode document;

    public CommandOpenApiController(ObjectMapper mapper, CommandTypeRegistry registry, CommandGateway gateway,
                                    String path) {
        this(mapper, registry, gateway, path, false);
    }

    public CommandOpenApiController(ObjectMapper mapper, CommandTypeRegistry registry, CommandGateway gateway,
                                    String path, boolean validationDetails) {
        document = new CommandOpenApi(mapper, gateway.idempotencyPolicy()).generate(registry, path, validationDetails);
    }

    /** Return a standalone contract for an application mounted at the origin root. */
    public JsonNode document() {
        return document(UriComponentsBuilder.newInstance());
    }

    @GetMapping(value = "${commandkit.web.path:/commands}/openapi.json", produces = MediaType.APPLICATION_JSON_VALUE)
    public JsonNode document(UriComponentsBuilder servletMapping) {
        // MVC supplies the effective context and servlet mapping. Keep the host out of same-origin contracts.
        var prefix = servletMapping.build().getPath();
        var result = document.deepCopy();
        result.putArray("servers").addObject().put("url", prefix == null || prefix.isEmpty() ? "/" : prefix);

        return result;
    }
}
