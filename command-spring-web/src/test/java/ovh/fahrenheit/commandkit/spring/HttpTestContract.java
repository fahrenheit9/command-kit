package ovh.fahrenheit.commandkit.spring;

/** Expected wire values kept independent of the production defaults. */
final class HttpTestContract {

    static final String COMMANDS_PATH = "/commands";

    static final String COMMAND_ID_HEADER = "Command-Id";

    static final String REPLAY_HEADER = "Idempotency-Replayed";

    static final String CORRELATION_ID_HEADER = "Correlation-Id";

    private HttpTestContract() {
    }
}
