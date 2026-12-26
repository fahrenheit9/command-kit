package ovh.fahrenheit.commandkit.example.postgresql;

import org.jooq.SQLDialect;
import org.jooq.impl.DSL;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import ovh.fahrenheit.commandkit.core.Command;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ResultFormatTest {

    record Write() implements Command<String> {
    }

    @Test
    void rejectsAmbiguousRegistrationsAtConstruction() {
        // Arrange
        var manager = new DataSourceTransactionManager(new DriverManagerDataSource());
        var format = new ResultFormat<>(Write.class, "text", 1,
                value -> value.getBytes(UTF_8), bytes -> new String(bytes, UTF_8));

        // Act & Assert
        assertThatThrownBy(() -> new PostgresExecutionStore(DSL.using(SQLDialect.POSTGRES), manager, format, format))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Duplicate");
    }

    @Test
    void requiresAnExplicitNameAndPositiveVersion() {
        // Act & Assert
        assertThatThrownBy(() -> new ResultFormat<>(Write.class, " ", 1,
                value -> value.getBytes(UTF_8), bytes -> new String(bytes, UTF_8)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ResultFormat<>(Write.class, "text", 0,
                value -> value.getBytes(UTF_8), bytes -> new String(bytes, UTF_8)))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
