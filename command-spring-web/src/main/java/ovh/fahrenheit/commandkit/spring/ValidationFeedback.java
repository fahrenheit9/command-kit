package ovh.fahrenheit.commandkit.spring;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.ElementKind;
import org.jspecify.annotations.Nullable;
import org.springframework.http.ProblemDetail;
import ovh.fahrenheit.commandkit.core.CommandValidationException;
import tools.jackson.databind.ObjectMapper;

import java.util.Comparator;
import java.util.Objects;

/** Projects public input properties and standard Jakarta codes only. */
final class ValidationFeedback {

    private final ObjectMapper mapper;

    private final @Nullable CommandValidationCodeMapper codes;

    ValidationFeedback(ObjectMapper mapper, @Nullable CommandValidationCodeMapper codes) {
        this.mapper = mapper;
        this.codes = codes;
    }

    void apply(ProblemDetail body, Exception failure, Object commandType) {
        if (failure instanceof ConstraintViolationException invalid) {
            var errors = invalid.getConstraintViolations().stream()
                    .filter(violation -> violation.getRootBeanClass() == commandType)
                    .map(this::fieldError)
                    .filter(Objects::nonNull)
                    .distinct()
                    .sorted(Comparator.comparing(FieldError::field).thenComparing(FieldError::code))
                    .toList();
            if (!errors.isEmpty()) {
                body.setProperty("errors", errors);
            }
        } else if (failure instanceof CommandValidationException invalid && codes != null) {
            var code = codes.code(invalid);
            if (code != null && code.matches("[A-Za-z][A-Za-z0-9_.-]{0,63}")) {
                body.setProperty("code", code);
            }
        }
    }

    record FieldError(String field, String code) {
    }

    ////////////////////
    // HELPER METHODS
    ////////////////////

    private @Nullable FieldError fieldError(ConstraintViolation<?> violation) {
        var annotation = violation.getConstraintDescriptor().getAnnotation().annotationType();
        if (!annotation.getPackageName().equals("jakarta.validation.constraints")) {
            return null;
        }

        var type = mapper.constructType(violation.getRootBeanClass());
        var path = new StringBuilder();
        var context = mapper._deserializationContext();
        for (var node : violation.getPropertyPath()) {
            if (node.isInIterable()) {
                if (node.getIndex() == null || !type.isContainerType() || type.isMapLikeType()) {
                    return null;
                }
                path.append('[').append(node.getIndex()).append(']');
                type = type.getContentType();
            }

            if (node.getKind() == ElementKind.CONTAINER_ELEMENT) {
                continue;
            }

            if (node.getKind() != ElementKind.PROPERTY) {
                return null;
            }

            var description = context.introspectBeanDescriptionForCreation(type);
            var property = description.findProperties().stream()
                    .filter(candidate -> candidate.couldDeserialize() && candidate.getInternalName().equals(node.getName()))
                    .findFirst().orElse(null);
            // Ignored record components can still appear as creator parameters.
            var inputs = context.findRootValueDeserializer(type).getKnownPropertyNames();
            if (property == null || description.getIgnoredPropertyNames().contains(node.getName())
                    || inputs == null || !inputs.contains(property.getName())) {
                return null;
            }

            if (!path.isEmpty()) {
                path.append('.');
            }
            path.append(property.getName());
            type = property.getPrimaryType();
        }

        return path.isEmpty() ? null : new FieldError(path.toString(), annotation.getSimpleName());
    }
}
