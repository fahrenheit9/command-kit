package ovh.fahrenheit.commandkit.example.postgresql;

import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.impl.DSL;
import ovh.fahrenheit.commandkit.core.CommandReceipt;
import ovh.fahrenheit.commandkit.core.CommandSubmission;
import ovh.fahrenheit.commandkit.example.postgresql.generated.tables.records.CommandKitExecutionRecord;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import static ovh.fahrenheit.commandkit.example.postgresql.generated.tables.CommandKitExecution.COMMAND_KIT_EXECUTION;

final class ExecutionRepository {

    private final DSLContext sql;

    ExecutionRepository(DSLContext sql) {
        this.sql = sql;
    }

    boolean reserve(String[] components, CommandSubmission<?> request, CommandReceipt candidate,
                    ResultFormat<?> format) {
        var table = COMMAND_KIT_EXECUTION;

        return sql.insertInto(table)
                .set(table.SCOPE, components)
                .set(table.RETRY_KEY, request.idempotencyKey().value())
                .set(table.COMMAND_ID, candidate.commandId().value())
                .set(table.ACCEPTED_AT, candidate.acceptedAt().toString())
                .set(table.COMMAND_TYPE, request.type())
                .set(table.FINGERPRINT, request.fingerprint().value())
                .set(table.RESULT_FORMAT, format.name())
                .set(table.RESULT_VERSION, format.version())
                .onConflict(table.SCOPE, table.RETRY_KEY)
                .doNothing()
                .execute() == 1;
    }

    CommandKitExecutionRecord lock(String[] components, UUID key) {
        // A fresh statement sees the winning commit at READ COMMITTED.
        return sql.selectFrom(COMMAND_KIT_EXECUTION)
                .where(reservation(components, key))
                .forUpdate()
                .fetchSingle();
    }

    void complete(String[] components, UUID key, byte[] bytes) {
        var table = COMMAND_KIT_EXECUTION;

        int updated = sql.update(table)
                .set(table.RESULT_BYTES, bytes)
                .set(table.COMPLETED_AT, DSL.function(DSL.name("clock_timestamp"), OffsetDateTime.class))
                .where(reservation(components, key).and(table.COMPLETED_AT.isNull()))
                .execute();

        if (updated != 1) {
            throw new IllegalStateException("Command reservation lost");
        }
    }

    int deleteCompletedBefore(Instant cutoff, int limit) {
        if (limit < 1) {
            throw new IllegalArgumentException("Cleanup limit must be positive");
        }

        var table = COMMAND_KIT_EXECUTION;
        var expired = sql.select(table.SCOPE, table.RETRY_KEY)
                .from(table)
                .where(table.COMPLETED_AT.lt(cutoff.atOffset(ZoneOffset.UTC)))
                .orderBy(table.COMPLETED_AT)
                .limit(limit)
                .forUpdate()
                .skipLocked();

        return sql.deleteFrom(table)
                .where(DSL.row(table.SCOPE, table.RETRY_KEY).in(expired))
                .execute();
    }

    ////////////////////
    // HELPER METHODS
    ////////////////////

    private static Condition reservation(String[] components, UUID key) {
        var table = COMMAND_KIT_EXECUTION;

        return table.SCOPE.eq(components).and(table.RETRY_KEY.eq(key));
    }
}
