package ovh.fahrenheit.commandkit.test;

import ovh.fahrenheit.commandkit.core.Command;
import ovh.fahrenheit.commandkit.core.CommandBus;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;

/** Records attempted dispatches by reference. Use a fresh bus per test. */
public final class RecordingCommandBus implements CommandBus {

    private final List<Command<?>> attempts = new ArrayList<>();

    private final Map<Class<?>, Supplier<?>> outcomes = new HashMap<>();

    /** Configures the outcome for an exact command class, replacing any previous outcome. */
    public <R> Stub<R> when(Class<? extends Command<R>> type) {
        return new Stub<>(Objects.requireNonNull(type));
    }

    @Override
    public synchronized <R> R dispatch(Command<R> command) {
        attempts.add(Objects.requireNonNull(command));

        var outcome = outcomes.get(command.getClass());
        if (outcome == null) {
            throw new AssertionError("No outcome configured for " + command.getClass().getName());
        }

        // The class passed to when fixes the result type of its supplier.
        @SuppressWarnings("unchecked")
        var result = (R) outcome.get();

        return result;
    }

    /** Checks for at least one equal command without printing its payload. */
    public synchronized void assertDispatched(Command<?> expected) {
        Objects.requireNonNull(expected);
        if (!attempts.contains(expected)) {
            throw new AssertionError("Missing expected dispatch of " + expected.getClass().getName());
        }
    }

    /** Checks that no command of this exact class was dispatched. */
    public synchronized void assertNotDispatched(Class<? extends Command<?>> type) {
        Objects.requireNonNull(type);
        if (attempts.stream().anyMatch(command -> command.getClass() == type)) {
            throw new AssertionError("Unexpected dispatch of " + type.getName());
        }
    }

    /** Counts all attempts, including failures. */
    public synchronized void assertDispatchCount(int expected) {
        if (attempts.size() != expected) {
            throw new AssertionError("Expected " + expected + " dispatches but recorded " + attempts.size());
        }
    }

    /** A repeatable outcome for a command with result type R. */
    public final class Stub<R> {

        private final Class<? extends Command<R>> type;

        private Stub(Class<? extends Command<R>> type) {
            this.type = type;
        }

        /** Returns the same reference on every dispatch. Use null for Void. */
        public void thenReturn(R result) {
            synchronized (RecordingCommandBus.this) {
                outcomes.put(type, () -> result);
            }
        }

        /** Throws the supplied exception on every dispatch. */
        public void thenThrow(RuntimeException failure) {
            Objects.requireNonNull(failure);

            synchronized (RecordingCommandBus.this) {
                outcomes.put(type, () -> {
                    throw failure;
                });
            }
        }
    }
}
