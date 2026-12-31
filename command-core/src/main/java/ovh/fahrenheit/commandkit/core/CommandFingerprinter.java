package ovh.fahrenheit.commandkit.core;

import javax.crypto.Mac;
import javax.crypto.SecretKey;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Objects;

/** Computes replay fingerprints from stable input bytes. Use HMAC for sensitive inputs. */
public final class CommandFingerprinter {

    public static final CommandFingerprinter SHA256 = new CommandFingerprinter("v1:sha256:", null);

    private final String prefix;

    private final SecretKey key;

    private CommandFingerprinter(String prefix, SecretKey key) {
        this.prefix = prefix;
        this.key = key;
    }

    /** The host supplies a dedicated secret and a public, stable key identifier. */
    public static CommandFingerprinter hmacSha256(String keyId, SecretKey key) {
        if (keyId == null || !keyId.matches("[A-Za-z0-9._-]{1,64}")) {
            throw new IllegalArgumentException("Invalid fingerprint key ID");
        }

        var fingerprinter = new CommandFingerprinter("v1:hmac-sha256:" + keyId + ":",
                Objects.requireNonNull(key, "Fingerprint key is required"));
        fingerprinter.newMac();

        return fingerprinter;
    }

    public CommandFingerprint fingerprint(String input) {
        try {
            var encoded = StandardCharsets.UTF_8.newEncoder().encode(CharBuffer.wrap(input));
            if (encoded.hasArray()) {
                return fingerprint(encoded.array(), encoded.arrayOffset() + encoded.position(), encoded.remaining());
            }

            var bytes = new byte[encoded.remaining()];
            encoded.get(bytes);

            return fingerprint(bytes);
        } catch (CharacterCodingException exception) {
            throw new IllegalArgumentException("Fingerprint input contains malformed Unicode", exception);
        }
    }

    public CommandFingerprint fingerprint(byte[] input) {
        Objects.requireNonNull(input, "Fingerprint input is required");

        return fingerprint(input, 0, input.length);
    }

    ////////////////////
    // HELPER METHODS
    ////////////////////

    private CommandFingerprint fingerprint(byte[] input, int offset, int length) {
        try {
            byte[] digest;
            if (key == null) {
                var sha = MessageDigest.getInstance("SHA-256");
                sha.update(input, offset, length);
                digest = sha.digest();
            } else {
                var mac = newMac();
                mac.update(input, offset, length);
                digest = mac.doFinal();
            }

            return new CommandFingerprint(prefix + HexFormat.of().formatHex(digest));
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private Mac newMac() {
        try {
            var mac = Mac.getInstance("HmacSHA256");
            mac.init(key);

            return mac;
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("Cannot initialize the command fingerprint key", exception);
        }
    }
}
