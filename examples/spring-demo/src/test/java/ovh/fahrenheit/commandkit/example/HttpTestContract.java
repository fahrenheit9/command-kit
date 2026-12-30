package ovh.fahrenheit.commandkit.example;

/** Expected wire values kept independent of the production defaults. */
final class HttpTestContract {

    static final String CONTEXT_PATH = "/api";

    static final String COMMANDS_PATH = CONTEXT_PATH + "/commands";

    static final String USERS_PATH = CONTEXT_PATH + "/users";

    static final String COMMAND_ID_HEADER = "Command-Id";

    static final String REPLAY_HEADER = "Idempotency-Replayed";

    private HttpTestContract() {
    }
}
