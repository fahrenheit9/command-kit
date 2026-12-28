package ovh.fahrenheit.commandkit.spring;

import org.springframework.util.ClassUtils;
import tools.jackson.databind.JavaType;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import java.math.BigInteger;
import java.time.temporal.TemporalAccessor;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** Reads wire properties in the direction in which Jackson processes them. */
final class CommandJsonSchemas {

    private static final Set<Class<?>> INTEGERS = Set.of(
            Byte.class, Short.class, Integer.class, Long.class, BigInteger.class);

    private final ObjectMapper mapper;

    CommandJsonSchemas(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    ObjectNode input(JavaType type) {
        return schema(type, true, new HashSet<>());
    }

    ObjectNode output(JavaType type) {
        return schema(type, false, new HashSet<>());
    }

    ////////////////////
    // HELPER METHODS
    ////////////////////

    private ObjectNode schema(JavaType type, boolean input, Set<JavaType> parents) {
        var node = mapper.createObjectNode();
        var raw = ClassUtils.resolvePrimitiveIfNecessary(type.getRawClass());
        if (raw == Object.class || JsonNode.class.isAssignableFrom(raw) || parents.size() >= 16 || !parents.add(type)) {
            return node;
        }

        try {
            if (type.isReferenceType()) {
                return schema(type.getReferencedType(), input, parents);
            }
            if (raw == UUID.class) {
                return node.put("type", "string").put("format", "uuid");
            }
            if (raw == byte[].class || raw == Character.class
                    || CharSequence.class.isAssignableFrom(raw) || TemporalAccessor.class.isAssignableFrom(raw)) {
                return node.put("type", "string");
            }
            if (raw == Boolean.class) {
                return node.put("type", "boolean");
            }
            if (INTEGERS.contains(raw)) {
                return node.put("type", "integer");
            }
            if (Number.class.isAssignableFrom(raw)) {
                return node.put("type", "number");
            }
            if (type.isContainerType()) {
                var map = type.isMapLikeType();
                node.put("type", map ? "object" : "array");
                node.set(map ? "additionalProperties" : "items", schema(type.getContentType(), input, parents));
                return node;
            }
            var bean = input ? mapper._deserializationContext().introspectBeanDescription(type)
                    : mapper._serializationContext().introspectBeanDescription(type);
            var value = bean.findJsonValueAccessor();
            if (value != null && !input) {
                return schema(value.getType(), false, parents);
            }
            if (type.isEnumType()) {
                return node.put("type", "string");
            }

            node.put("type", "object");
            var properties = node.putObject("properties");
            var required = mapper.createArrayNode();
            for (var field : bean.findProperties()) {
                if (input ? field.couldDeserialize() : field.couldSerialize()) {
                    properties.set(field.getName(), schema(field.getPrimaryType(), input, parents));
                    if (input && field.isRequired()) {
                        required.add(field.getName());
                    }
                }
            }
            if (!required.isEmpty()) {
                node.set("required", required);
            }
            if (input) {
                node.put("additionalProperties", false);
            }
            return node;
        } finally {
            parents.remove(type);
        }
    }
}
