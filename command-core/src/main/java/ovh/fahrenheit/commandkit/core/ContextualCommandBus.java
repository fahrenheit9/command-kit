package ovh.fahrenheit.commandkit.core;

/**
 * Base for synchronous buses that participate in the gateway's command context.
 * Public dispatch starts a new attempt. A routing layer can forward the same
 * command to its delegate without creating an artificial child. Forwarding preserves null results.
 */
public abstract class ContextualCommandBus implements CommandBus {

    @Override
    public <R> R dispatch(Command<R> command) {
        return CommandContext.dispatch(command, metadataProvider(), () -> dispatchInContext(command));
    }

    /** Returns the root metadata provider, or null to use no provider. */
    protected CommandMetadataProvider metadataProvider() {
        return null;
    }

    static CommandMetadataProvider providerOf(CommandBus bus) {
        return bus instanceof ContextualCommandBus contextual ? contextual.metadataProvider() : null;
    }

    /** Runs inside the bound attempt and may return a null business result. */
    protected abstract <R> R dispatchInContext(Command<R> command);

    /** Continues the current attempt through a delegate bus. */
    protected static <R> R forward(CommandBus bus, Command<R> command) {
        return CommandContext.forward(bus, command);
    }
}
