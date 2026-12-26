package ovh.fahrenheit.commandkit.example.postgresql;

import ovh.fahrenheit.commandkit.core.Command;

import java.util.Objects;
import java.util.function.Function;

/**
 * An application-owned, versioned representation of a command result.
 * Use a stable name independent of the transport. SQL NULL bypasses both functions.
 * Decode only the expected type and reject incompatible bytes.
 *
 * @param <R> the command's declared result
 */
public record ResultFormat<R>(Class<? extends Command<R>> command, String name, int version,
                              Function<R, byte[]> encode, Function<byte[], R> decode) {

    public ResultFormat {
        Objects.requireNonNull(command);
        Objects.requireNonNull(encode);
        Objects.requireNonNull(decode);
        if (name == null || name.isBlank() || version < 1) {
            throw new IllegalArgumentException("A result format requires a name and a positive version");
        }
    }
}
