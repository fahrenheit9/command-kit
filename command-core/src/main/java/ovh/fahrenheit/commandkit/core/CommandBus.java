package ovh.fahrenheit.commandkit.core;

/** Dispatches a command to its registered handler and returns its application result. */
public interface CommandBus {

    static CommandBusBuilder builder() {
        return new CommandBusBuilder();
    }

    /** Optional dispatch policy exposed to gateways before replay lookup. */
    default CommandAuthorizer authorizer() {
        return null;
    }

    <R> R dispatch(Command<R> command);
}
