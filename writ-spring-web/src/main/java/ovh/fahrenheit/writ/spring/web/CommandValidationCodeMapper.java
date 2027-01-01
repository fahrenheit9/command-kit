package ovh.fahrenheit.writ.spring.web;

import org.jspecify.annotations.Nullable;
import ovh.fahrenheit.writ.core.CommandValidationException;

/** Map known business failures to public constants. Return null for unmapped failures. */
@FunctionalInterface
public interface CommandValidationCodeMapper {

    @Nullable String code(CommandValidationException failure);
}
