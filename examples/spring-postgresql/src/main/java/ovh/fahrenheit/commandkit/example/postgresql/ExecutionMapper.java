package ovh.fahrenheit.commandkit.example.postgresql;

import ovh.fahrenheit.commandkit.core.CommandExecution;
import ovh.fahrenheit.commandkit.core.CommandId;
import ovh.fahrenheit.commandkit.core.CommandReceipt;
import ovh.fahrenheit.commandkit.core.CommandSubmission;
import ovh.fahrenheit.commandkit.core.IdempotencyConflictException;
import ovh.fahrenheit.commandkit.example.postgresql.generated.tables.records.CommandKitExecutionRecord;

import java.time.Instant;
import java.util.Objects;

final class ExecutionMapper {

    static <R> byte[] encode(R result, ResultFormat<R> format) {
        return result == null ? null : Objects.requireNonNull(format.encode().apply(result));
    }

    static <R> CommandExecution<R> replay(CommandKitExecutionRecord row,
                                           CommandSubmission<R> request,
                                           ResultFormat<R> format) {
        if (!request.type().equals(row.getCommandType())
                || !request.fingerprint().value().equals(row.getFingerprint())) {
            throw new IdempotencyConflictException();
        }
        if (row.getCompletedAt() == null) {
            throw new IllegalStateException("Command execution already in progress");
        }
        if (!format.name().equals(row.getResultFormat())
                || format.version() != row.getResultVersion()) {
            throw new IllegalStateException("Incompatible stored result format");
        }

        var receipt = new CommandReceipt(new CommandId(row.getCommandId()),
                request.idempotencyKey(), request.type(), Instant.parse(row.getAcceptedAt()));
        var bytes = row.getResultBytes();
        var result = bytes == null ? null : Objects.requireNonNull(format.decode().apply(bytes));

        return new CommandExecution<>(receipt, result, true);
    }
}
