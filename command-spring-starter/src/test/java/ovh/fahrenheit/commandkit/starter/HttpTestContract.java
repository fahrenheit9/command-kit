package ovh.fahrenheit.commandkit.starter;

/** Expected wire values kept independent of the production defaults. */
final class HttpTestContract {

    static final String COMMANDS_PATH = "/commands";

    static final String CUSTOM_COMMANDS_PATH = "/custom" + COMMANDS_PATH;

    static final String OPENAPI_SUFFIX = "/openapi.json";

    static final String CUSTOM_OPENAPI_PATH = CUSTOM_COMMANDS_PATH + OPENAPI_SUFFIX;

    static final String COMMAND_ID_HEADER = "Command-Id";

    static final String REPLAY_HEADER = "Idempotency-Replayed";

    private HttpTestContract() {
    }
}
