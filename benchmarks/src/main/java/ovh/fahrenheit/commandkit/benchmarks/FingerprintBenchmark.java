package ovh.fahrenheit.commandkit.benchmarks;

import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import ovh.fahrenheit.commandkit.core.CommandFingerprint;
import ovh.fahrenheit.commandkit.core.CommandFingerprinter;

import javax.crypto.KeyGenerator;
import java.security.NoSuchAlgorithmException;

import static java.nio.charset.StandardCharsets.UTF_8;

@State(Scope.Benchmark)
public class FingerprintBenchmark {

    @Param({"128", "1024", "10240", "102400"})
    public int bytes;

    @Param({"SHA256", "HMAC"})
    public String algorithm;

    private CommandFingerprinter fingerprinter;

    private String payload;

    private byte[] encoded;

    @Setup
    public void setup() throws NoSuchAlgorithmException {
        fingerprinter = switch (algorithm) {
            case "SHA256" -> CommandFingerprinter.SHA256;
            case "HMAC" -> CommandFingerprinter.hmacSha256("trial", KeyGenerator.getInstance("HmacSHA256").generateKey());
            default -> throw new IllegalArgumentException("Unknown algorithm");
        };

        var template = "{\"userId\":123,\"title\":\"Café\",\"notes\":\"%s\"}";
        var length = bytes - template.formatted("").getBytes(UTF_8).length;
        var line = "Please confirm the new delivery address. ";
        payload = template.formatted(line.repeat(length / line.length() + 1).substring(0, length));
        encoded = payload.getBytes(UTF_8);
    }

    @Benchmark
    public CommandFingerprint fromBytes() {
        return fingerprinter.fingerprint(encoded);
    }

    @Benchmark
    public CommandFingerprint fromString() {
        return fingerprinter.fingerprint(payload);
    }
}
