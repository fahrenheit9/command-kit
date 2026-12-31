package ovh.fahrenheit.commandkit.core;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import javax.crypto.spec.SecretKeySpec;
import java.util.Arrays;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CommandFingerprintTest {

    private static final String HMAC_ALGORITHM = "HmacSHA256";

    private static final int KEY_BYTES = 32;

    private static final String KEY_ID = "test";

    @Test
    void concurrentTextFingerprintsMatchOnlyTheEncodedBytes() throws Exception {
        // Arrange
        var key = new SecretKeySpec(new byte[KEY_BYTES], HMAC_ALGORITHM);
        var policies = new CommandFingerprinter[] {
                CommandFingerprinter.SHA256, CommandFingerprinter.hmacSha256(KEY_ID, key)
        };
        var inputs = IntStream.range(0, 64)
                .mapToObj(index -> "Café 😀".repeat(index) + "x".repeat(index * 31))
                .toList();

        try (var pool = Executors.newFixedThreadPool(8)) {
            for (var policy : policies) {
                // Arrange
                var expected = inputs.stream().map(input -> policy.fingerprint(input.getBytes(UTF_8))).toList();

                // Act
                var actual = inputs.stream().map(input -> pool.submit(() -> policy.fingerprint(input))).toList();

                // Assert
                for (int index = 0; index < inputs.size(); index++) {
                    assertThat(actual.get(index).get(5, TimeUnit.SECONDS)).isEqualTo(expected.get(index));
                }
            }
        }
    }

    @Test
    void matchesRfc4231TestCaseOneAndRoundTripsTheVersionedValue() {
        // Arrange
        var bytes = new byte[20];
        Arrays.fill(bytes, (byte) 0x0b);
        var key = new SecretKeySpec(bytes, HMAC_ALGORITHM);
        var policy = CommandFingerprinter.hmacSha256("test-1", key);

        // Act
        var fingerprint = policy.fingerprint("Hi There");

        // Assert
        assertThat(fingerprint.value()).isEqualTo(
                "v1:hmac-sha256:test-1:b0344c61d8db38535ca8afceaf0bf12b881dc200c9833da726e9376c2e32cff7");
        assertThat(new CommandFingerprint(fingerprint.value())).isEqualTo(fingerprint);
        assertThat(CommandFingerprinter.hmacSha256("test-2", key).fingerprint("Hi There"))
                .isNotEqualTo(fingerprint);
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "v1:sha256:1234", "v2:sha256:unknown", "v1:hmac-sha256::invalid"})
    void rejectsLegacyUnknownAndMalformedStorageFormats(String stored) {
        // Act & Assert
        assertThatThrownBy(() -> new CommandFingerprint(stored))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Invalid or unsupported command fingerprint");
    }

    @Test
    void rejectsUnpairedSurrogatesBeforeHashingOrSigning() {
        // Arrange
        var key = new SecretKeySpec(new byte[KEY_BYTES], HMAC_ALGORITHM);
        var hmac = CommandFingerprinter.hmacSha256(KEY_ID, key);

        // Act & Assert
        for (var policy : new CommandFingerprinter[] {CommandFingerprinter.SHA256, hmac}) {
            assertThatThrownBy(() -> policy.fingerprint("private\uD800"))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("Fingerprint input contains malformed Unicode");
            assertThatThrownBy(() -> policy.fingerprint("\uDC00"))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThat(policy.fingerprint("😀")).isEqualTo(policy.fingerprint(
                    new byte[] {(byte) 0xf0, (byte) 0x9f, (byte) 0x98, (byte) 0x80}));
        }
    }

    @Test
    void redactsComparisonValuesAndCommandsInDiagnostics() {
        // Arrange
        var key = new IdempotencyKey(UUID.randomUUID());
        var fingerprint = CommandFingerprinter.SHA256.fingerprint("abc");

        // Act
        var submission = new CommandSubmission<>(new Input("private"), "input", key, fingerprint);

        // Assert
        assertThat(fingerprint.value()).isEqualTo(
                "v1:sha256:ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
        assertThat(fingerprint.toString()).doesNotContain(fingerprint.value());
        assertThat(submission.toString()).doesNotContain("private", fingerprint.value(), key.value().toString());
    }

    @Test
    void requiresKeyAndFingerprintTogether() {
        // Arrange
        var key = new IdempotencyKey(UUID.randomUUID());
        var command = new Input("test");

        // Act & Assert
        assertThatThrownBy(() -> new CommandSubmission<>(command, "input", key, null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new CommandSubmission<>(command, "input", null,
                CommandFingerprinter.SHA256.fingerprint("test"))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> CommandFingerprinter.hmacSha256("bad:id", null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    record Input(String value) implements Command<String> {
    }
}
