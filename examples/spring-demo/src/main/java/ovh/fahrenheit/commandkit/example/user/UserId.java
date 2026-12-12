package ovh.fahrenheit.commandkit.example.user;

import java.util.Objects;
import java.util.UUID;

public record UserId(UUID value) {

    public UserId {
        Objects.requireNonNull(value, "User ID is required");
    }
}
