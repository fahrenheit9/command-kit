package ovh.fahrenheit.commandkit.spring.openapi;

import io.swagger.v3.core.converter.AnnotatedType;
import io.swagger.v3.core.converter.ModelConverterContextImpl;
import io.swagger.v3.core.jackson.ModelResolver;
import io.swagger.v3.core.jackson.TypeNameResolver;
import io.swagger.v3.core.util.Json31;
import tools.jackson.databind.JavaType;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;

/** Resolve schemas with the host's Jackson configuration and document-local model names. */
final class CommandJsonSchemas {

    private static final String PREFIX = "#/components/schemas/";

    private final ModelResolver resolver;

    private final ObjectNode components;

    CommandJsonSchemas(ObjectMapper mapper, ObjectNode components) {
        this.components = components;
        resolver = new ModelResolver(mapper, new PublicNames()).openapi31(true);
    }

    ObjectNode input(JavaType type) {
        return resolve(type).put("type", "object").put("additionalProperties", false);
    }

    ObjectNode output(JavaType type) {
        if (type.hasRawClass(Object.class)) {
            // An Object result can be any JSON value, including a scalar or null.
            return components.objectNode();
        }

        var result = components.objectNode();
        var alternatives = result.putArray("anyOf");
        alternatives.add(resolve(type));
        alternatives.addObject().put("type", "null");

        return result;
    }

    ////////////////////
    // HELPER METHODS
    ////////////////////

    private ObjectNode resolve(JavaType type) {
        var context = new ModelConverterContextImpl(resolver);
        var schema = context.resolve(new AnnotatedType().type(type).schemaProperty(true));
        if (schema == null) {
            return components.objectNode();
        }

        ObjectNode node = Json31.mapper().valueToTree(schema);

        // Only publish models reachable from this wire schema, including recursive references.
        var references = new ArrayDeque<>(node.findValuesAsString("$ref"));
        while (!references.isEmpty()) {
            var reference = references.removeFirst();
            if (!reference.startsWith(PREFIX)) {
                continue;
            }

            var name = reference.substring(PREFIX.length());
            if (!components.has(name)) {
                var definition = context.getDefinedModels().get(name);
                if (definition == null) {
                    throw new IllegalStateException("Unresolved OpenAPI component reference");
                }

                ObjectNode model = Json31.mapper().valueToTree(definition);
                components.set(name, model);
                references.addAll(model.findValuesAsString("$ref"));
            }
        }

        return node;
    }

    private static final class PublicNames extends TypeNameResolver {

        private final Map<Class<?>, String> names = new HashMap<>();

        @Override
        protected String getNameOfClass(Class<?> type) {
            return names.computeIfAbsent(type, ignored -> "Shape" + (names.size() + 1));
        }
    }
}
