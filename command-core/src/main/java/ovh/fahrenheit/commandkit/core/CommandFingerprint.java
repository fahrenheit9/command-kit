package ovh.fahrenheit.commandkit.core;

import java.util.regex.Pattern;

/** Versioned comparison value. Persist the complete value, including algorithm and key ID. */
public record CommandFingerprint(String value) {

    private static final Pattern V1 = Pattern.compile("v1:(?:sha256|hmac-sha256:[A-Za-z0-9._-]{1,64}):[0-9a-f]{64}");

    public CommandFingerprint {
        if (value == null || !V1.matcher(value).matches()) {
            throw new IllegalArgumentException("Invalid or unsupported command fingerprint");
        }
    }

    @Override
    public String toString() {
        return "CommandFingerprint[redacted]";
    }
}
