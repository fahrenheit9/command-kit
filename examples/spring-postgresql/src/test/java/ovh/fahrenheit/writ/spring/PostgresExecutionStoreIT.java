package ovh.fahrenheit.writ.spring;

import org.flywaydb.core.Flyway;
import org.jooq.DSLContext;
import org.jooq.SQLDialect;
import org.jooq.impl.DSL;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.TransactionAwareDataSourceProxy;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionSystemException;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import ovh.fahrenheit.writ.core.Command;
import ovh.fahrenheit.writ.core.CommandFingerprinter;
import ovh.fahrenheit.writ.core.CommandGateway;
import ovh.fahrenheit.writ.core.CommandId;
import ovh.fahrenheit.writ.core.CommandReceipt;
import ovh.fahrenheit.writ.core.CommandSubmission;
import ovh.fahrenheit.writ.core.IdempotencyConflictException;
import ovh.fahrenheit.writ.core.IdempotencyKey;
import ovh.fahrenheit.writ.core.IdempotencyScope;
import ovh.fahrenheit.writ.example.postgresql.PostgresDemo;
import ovh.fahrenheit.writ.example.postgresql.PostgresExecutionStore;
import ovh.fahrenheit.writ.example.postgresql.ResultFormat;
import ovh.fahrenheit.writ.example.user.command.CreateUserCommand;
import ovh.fahrenheit.writ.store.testkit.ScopedExecutionStoreContract;

import javax.sql.DataSource;
import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(classes = PostgresDemo.class)
@AutoConfigureMockMvc
@Testcontainers
class PostgresExecutionStoreIT extends ScopedExecutionStoreContract {

    // Command Kit 0.7.1 SHA256 output for "legacy", independent of the current implementation.
    private static final String LEGACY_FINGERPRINT =
            "v1:sha256:c49fea7425fa7f8699897a97c159c6690267d9003bb78c53fafa8fc15c325d84";

    private static final String NOTIFY_FORMAT = "notify";

    private static final int NOTIFY_VERSION = 1;

    private static final String FIRST = "first";

    private static final String SECOND = "second";

    private static final String COMMITTED = "committed";

    private static final String EFFECTS_SQL = "SELECT message FROM effects";

    private static final String LOCK_NOT_AVAILABLE = "55P03";

    private static final String CONTEXT_PATH = "/api";

    private static final String COMMANDS_PATH = CONTEXT_PATH + "/commands";

    private static final String USERS_PATH = CONTEXT_PATH + "/users";

    private static final String REPLAY_HEADER = "Idempotency-Replayed";

    @Container
    @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine");

    static final ResultFormat<String> TEXT = new ResultFormat<>(Write.class, "text", 1,
            value -> value.getBytes(UTF_8), bytes -> new String(bytes, UTF_8));

    @DynamicPropertySource
    static void configureKey(DynamicPropertyRegistry properties) {
        var key = new byte[32];
        new SecureRandom().nextBytes(key);
        properties.add("demo.hmac-key", () -> Base64.getEncoder().encodeToString(key));
    }

    @Autowired
    MockMvc mvc;

    @Autowired
    DataSource source;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    DSLContext sql;

    @Autowired
    PlatformTransactionManager manager;

    @Autowired
    CommandGateway gateway;

    PostgresExecutionStore store;

    @BeforeEach
    void resetData() {
        jdbc.execute("TRUNCATE command_kit_execution, effects, demo_users");
        store = new PostgresExecutionStore(sql, manager, TEXT);
    }

    @Override
    protected PostgresExecutionStore newStore(Runnable beforeReservation) {
        var independent = new DataSourceTransactionManager(source) {
            @Override
            protected void prepareTransactionalConnection(Connection connection,
                                                            TransactionDefinition definition)
                    throws SQLException {
                super.prepareTransactionalConnection(connection, definition);
                beforeReservation.run();
            }
        };

        return new PostgresExecutionStore(sql, independent, TEXT);
    }

    @Override
    protected int committedEffects() {
        return jdbc.queryForObject("SELECT count(*) FROM effects", Integer.class);
    }

    @Override
    protected void writeEffect(String text) {
        jdbc.update("INSERT INTO effects VALUES (?)", text);
    }

    @Test
    void bootGatewayPersistsAndReplaysOneUser() {
        // Arrange
        var command = new CreateUserCommand("Hello");
        var request = new CommandSubmission<>(command, "CreateUser", key,
                CommandFingerprinter.SHA256.fingerprint(command.name()));

        // Act
        var first = gateway.execute(request);
        var replay = gateway.execute(request);

        // Assert
        assertThat(first.replayed()).isFalse();
        assertThat(replay).isEqualTo(first.asReplay());
        assertThat(jdbc.queryForList("SELECT id FROM demo_users", UUID.class)).containsExactly(first.result().value());
    }

    @Test
    void outerRollbackDiscardsBothTheUserAndReceipt() {
        // Arrange
        var command = new CreateUserCommand("Rollback");
        var request = new CommandSubmission<>(command, "CreateUser", key,
                CommandFingerprinter.SHA256.fingerprint(command.name()));

        // Act
        new TransactionTemplate(manager).executeWithoutResult(status -> {
            gateway.execute(request);
            status.setRollbackOnly();
        });

        // Assert
        assertThat(jdbc.queryForObject("SELECT count(*) FROM demo_users", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM command_kit_execution", Integer.class)).isZero();
    }

    @Test
    void sharedHttpApiReplaysRegistrationsAndVoidCommands() throws Exception {
        // Arrange
        var registration = """
                {"name":"Ada","email":"ada@example.org"}
                """;
        var registerKey = UUID.randomUUID();

        // Act & Assert
        var id = submit("RegisterUser", registration, registerKey)
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        submit("RegisterUser", registration, registerKey)
                .andExpect(header().string(REPLAY_HEADER, "true"))
                .andExpect(content().json(id));
        submit("RegisterUser", registration, UUID.randomUUID()).andExpect(status().isConflict());

        // Arrange
        var renameKey = UUID.randomUUID();
        var rename = """
                {"id":%s,"name":"Grace"}
                """.formatted(id);

        // Act & Assert
        submit("RenameUser", rename, renameKey).andExpect(status().isNoContent());
        submit("RenameUser", rename, renameKey)
                .andExpect(status().isNoContent())
                .andExpect(header().string(REPLAY_HEADER, "true"));
        mvc.perform(get(USERS_PATH).contextPath(CONTEXT_PATH)).andExpect(content().json("""
                [{"id":%s,"name":"Grace"}]
                """.formatted(id)));

        // Arrange
        var deleteKey = UUID.randomUUID();
        var delete = """
                {"id":%s}
                """.formatted(id);

        // Act & Assert
        submit("DeleteUser", delete, deleteKey).andExpect(status().isNoContent());
        submit("DeleteUser", delete, deleteKey)
                .andExpect(status().isNoContent())
                .andExpect(header().string(REPLAY_HEADER, "true"));
        submit("DeleteUser", delete, UUID.randomUUID()).andExpect(status().isNotFound());
        mvc.perform(get(USERS_PATH).contextPath(CONTEXT_PATH)).andExpect(content().json("[]"));
    }

    @Test
    void scopesPreserveBoundariesCaseAndGlobalIsolation() {
        // Arrange
        var request = submission("same");
        var one = IdempotencyScope.of("a:b", "c");
        var two = IdempotencyScope.of("a", "b:c");

        // Act
        var first = store.executeScoped(one, request, receipt(), () -> "one");
        var second = store.executeScoped(two, request, receipt(), () -> "two");
        var third = store.executeScoped(IdempotencyScope.of("A", "b:c"), request, receipt(), () -> "three");
        var global = store.execute(request, receipt(), () -> "global");

        // Assert
        assertThat(first.result()).isEqualTo("one");
        assertThat(second.result()).isEqualTo("two");
        assertThat(third.result()).isEqualTo("three");
        assertThat(global.result()).isEqualTo("global");
        assertThat(store.executeScoped(one, request, receipt(), () -> "unexpected")).isEqualTo(first.asReplay());
    }

    @Test
    void replaysVoidAndNullAndRejectsConflictingRetries() {
        // Arrange
        record Delete() implements Command<Void> {
        }
        var formats = new PostgresExecutionStore(sql, manager, TEXT,
                new ResultFormat<>(Delete.class, "delete", 1, ignored -> null, bytes -> null));

        // Act & Assert
        verifyReplayAndConflict(formats, new Delete(), null);
        verifyReplayAndConflict(formats, new Write("nullable"), null);
    }

    @Test
    void replaysLegacyEmptyAcknowledgementAsVoidWithoutDispatch() {
        // Arrange
        enum LegacyAck {
            INSTANCE
        }
        record LegacyNotify() implements Command<LegacyAck> {
        }
        record Notify() implements Command<Void> {
        }

        var legacy = new PostgresExecutionStore(sql, manager, TEXT,
                new ResultFormat<>(LegacyNotify.class, NOTIFY_FORMAT, NOTIFY_VERSION,
                        ignored -> new byte[0], bytes -> LegacyAck.INSTANCE));
        var formats = new PostgresExecutionStore(sql, manager, TEXT,
                new ResultFormat<>(Notify.class, NOTIFY_FORMAT, NOTIFY_VERSION, ignored -> null, bytes -> null));
        var original = receipt();
        var fingerprint = CommandFingerprinter.SHA256.fingerprint("{}");
        var previous = new CommandSubmission<>(new LegacyNotify(), original.type(), key, fingerprint);
        var request = new CommandSubmission<>(new Notify(), original.type(), key, fingerprint);
        legacy.execute(previous, original, () -> LegacyAck.INSTANCE);

        // Act
        var migrated = jdbc.update("""
                UPDATE command_kit_execution SET result_bytes = NULL
                WHERE command_type = ? AND result_format = ? AND result_version = ?
                  AND completed_at IS NOT NULL AND octet_length(result_bytes) = 0
                """, original.type(), NOTIFY_FORMAT, NOTIFY_VERSION);

        // Assert
        assertThat(migrated).isOne();

        // Act
        var replay = formats.execute(request, receipt(), () -> {
            throw new AssertionError("Unexpected second invocation");
        });

        // Assert
        assertThat(replay.replayed()).isTrue();
        assertThat(replay.receipt()).isEqualTo(original);
        assertThat(replay.result()).isNull();
    }

    @Test
    void commitFailureReleasesTheReservationAndRollsBackBusinessWrites() {
        // Arrange
        var request = submission(FIRST);

        // Act & Assert
        assertThatThrownBy(() -> store.execute(request, receipt(), () -> {
            writeEffect(FIRST);
            writeEffect(FIRST);

            return "duplicate";
        })).isInstanceOf(DataIntegrityViolationException.class).hasRootCauseInstanceOf(SQLException.class);
        assertThat(committedEffects()).isZero();

        // Act
        var retry = store.execute(request, receipt(), () -> {
            writeEffect(FIRST);

            return "ok";
        });

        // Assert
        assertThat(retry.replayed()).isFalse();
        assertThat(committedEffects()).isOne();
    }

    @Test
    void blockedContenderAcquiresTheKeyAfterRollback() throws Exception {
        // Act
        verifyConcurrentRollback(this::awaitBlockedReservation);

        // Assert
        assertThat(jdbc.queryForList(EFFECTS_SQL, String.class)).containsExactly(FIRST);
    }

    @Test
    void lockTimeoutSkipsDispatchAndRetryReplaysTheOwner() {
        // Arrange
        var request = submission(FIRST);
        var independent = new TransactionTemplate(manager);
        independent.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        var contender = new PostgresExecutionStore(sql, manager, TEXT);

        // Act
        var winner = new TransactionTemplate(manager).execute(status -> {
            var pending = store.execute(request, receipt(), () -> {
                writeEffect(FIRST);

                return COMMITTED;
            });

            // Act & Assert
            assertThatThrownBy(() -> independent.executeWithoutResult(other -> {
                jdbc.execute("SET LOCAL lock_timeout = '250ms'");
                jdbc.execute("SET LOCAL statement_timeout = '3s'");
                contender.execute(request, receipt(), this::unexpected);
            })).rootCause().isInstanceOfSatisfying(SQLException.class,
                    error -> assertThat(error.getSQLState()).isEqualTo(LOCK_NOT_AVAILABLE));

            return pending;
        });

        // Act
        var retry = contender.execute(request, receipt(), this::unexpected);

        // Assert
        assertThat(winner.replayed()).isFalse();
        assertThat(retry).isEqualTo(winner.asReplay());
        assertThat(committedEffects()).isOne();
    }

    @Test
    void lostCommitAcknowledgementReplaysTheDurableResult() {
        // Arrange
        var request = submission(FIRST);
        var original = receipt();
        var lostReply = new TransactionSystemException("Commit acknowledgement lost");
        var unreliable = new DataSourceTransactionManager(source) {
            @Override
            protected void doCommit(DefaultTransactionStatus status) {
                super.doCommit(status);
                throw lostReply;
            }
        };
        var writer = new PostgresExecutionStore(sql, unreliable, TEXT);

        // Act & Assert
        assertThatThrownBy(() -> writer.execute(request, original, () -> {
            writeEffect(FIRST);

            return COMMITTED;
        })).isSameAs(lostReply);

        // Act
        var recovered = store.execute(request, receipt(), this::unexpected);

        // Assert
        assertThat(recovered.replayed()).isTrue();
        assertThat(recovered.receipt()).isEqualTo(original);
        assertThat(recovered.result()).isEqualTo(COMMITTED);
        assertThat(jdbc.queryForList(EFFECTS_SQL, String.class)).containsExactly(FIRST);
    }

    @Test
    void disconnectedTransactionCanBeRetriedFromAnotherInstance() {
        // Arrange
        var request = submission(FIRST);
        var abandoned = receipt();
        var restarted = new PostgresExecutionStore(sql, new DataSourceTransactionManager(source), TEXT);

        // Act & Assert
        assertThatThrownBy(() -> new TransactionTemplate(manager).executeWithoutResult(status -> {
            store.execute(request, abandoned, () -> {
                writeEffect(FIRST);

                return "uncommitted";
            });

            try {
                DataSourceUtils.getConnection(source).close();
            } catch (SQLException failure) {
                throw new AssertionError(failure);
            }
        })).isInstanceOf(TransactionSystemException.class);

        // Assert
        assertThat(committedEffects()).isZero();

        // Act
        var recovered = restarted.execute(request, receipt(), () -> {
            writeEffect(SECOND);

            return COMMITTED;
        });

        // Assert
        assertThat(recovered.replayed()).isFalse();
        assertThat(recovered.receipt().commandId()).isNotEqualTo(abandoned.commandId());
        assertThat(recovered.result()).isEqualTo(COMMITTED);
        assertThat(jdbc.queryForList(EFFECTS_SQL, String.class)).containsExactly(SECOND);

        // Act & Assert
        assertThat(store.execute(request, receipt(), this::unexpected)).isEqualTo(recovered.asReplay());
    }

    @Test
    void cleanupBoundsEachBatch() {
        // Arrange
        var request = submission(FIRST);
        store.execute(request, receipt(), () -> "one");
        store.executeScoped(IdempotencyScope.of("another"), request, receipt(), () -> "two");
        var cutoff = Instant.parse("2030-01-01T00:00:00Z");
        jdbc.update("UPDATE command_kit_execution SET completed_at = '2029-01-01'");

        // Act & Assert
        assertThatThrownBy(() -> store.deleteCompletedBefore(cutoff, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThat(store.deleteCompletedBefore(cutoff, 1)).isOne();
        assertThat(store.deleteCompletedBefore(cutoff, 1)).isOne();
        assertThat(store.deleteCompletedBefore(cutoff, 1)).isZero();
    }

    @Test
    void resultEncodingFailureRollsBackWritesAndReleasesKey() {
        // Arrange
        var broken = new PostgresExecutionStore(sql, manager, new ResultFormat<>(Write.class, "text", 1, value -> {
            throw new IllegalArgumentException("Invalid result");
        }, TEXT.decode()));
        var request = submission(FIRST);

        // Act & Assert
        assertThatThrownBy(() -> broken.execute(request, receipt(), () -> {
            writeEffect(FIRST);

            return "invalid";
        })).hasMessage("Invalid result");
        assertThat(committedEffects()).isZero();
        assertThat(store.execute(request, receipt(), () -> "retry").replayed()).isFalse();
    }

    @Test
    void outerRollbackAndRecursiveClaimsLeaveNoCommittedResult() {
        // Arrange
        var request = submission(FIRST);

        // Act
        new TransactionTemplate(manager).executeWithoutResult(status -> {
            store.execute(request, receipt(), () -> {
                writeEffect(FIRST);

                return FIRST;
            });
            status.setRollbackOnly();
        });

        // Assert
        assertThat(committedEffects()).isZero();

        // Act & Assert
        assertThatThrownBy(() -> store.execute(request, receipt(), () ->
                store.execute(request, receipt(), () -> "nested").result()))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("in progress");
        assertThat(store.execute(request, receipt(), () -> "ok").replayed()).isFalse();
    }

    @Test
    void upgradePreservesOldResultsAndRejectsIncompatibleDataBeforeDispatch() {
        // Arrange
        var upgrade = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        upgrade.setSchema("upgrade");
        var migrations = Flyway.configure().dataSource(upgrade).schemas("upgrade");
        var jdbc = new JdbcTemplate(upgrade);
        var store = new PostgresExecutionStore(DSL.using(new TransactionAwareDataSourceProxy(upgrade), SQLDialect.POSTGRES),
                new DataSourceTransactionManager(upgrade), TEXT);

        // Act
        migrations.target("1").load().migrate();

        // Assert
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM pg_indexes WHERE schemaname = 'upgrade' AND tablename = 'command_kit_execution'
                AND indexname = 'command_kit_execution_completed_idx'
                """, Integer.class)).isOne();

        // Arrange
        var request = submission("legacy");
        jdbc.update("""
                INSERT INTO command_kit_execution VALUES
                ('{}', ?, '11111111-1111-1111-1111-111111111111', '2025-01-01T00:00:00.123456789Z',
                 'write', ?, 'text', 1, decode('6f6c64','hex'), now())
                """, key.value(), LEGACY_FINGERPRINT);

        // Act
        migrations.target("2").load().migrate();
        var replay = store.execute(request, receipt(), () -> {
            throw new AssertionError("Replaying a stored receipt must not repeat the write");
        });

        // Assert
        assertThat(replay.replayed()).isTrue();
        assertThat(replay.result()).isEqualTo("old");
        assertThat(replay.receipt().acceptedAt()).isEqualTo(Instant.parse("2025-01-01T00:00:00.123456789Z"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM demo_users", Integer.class)).isZero();

        // Act & Assert
        assertThatThrownBy(() -> jdbc.update("UPDATE command_kit_execution SET result_version = 0"))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("INSERT INTO command_kit_execution SELECT * FROM command_kit_execution"))
                .isInstanceOf(DataIntegrityViolationException.class);

        // Arrange
        jdbc.update("UPDATE command_kit_execution SET result_version = 2");

        // Act & Assert
        assertThatThrownBy(() -> store.execute(request, receipt(), this::unexpected))
                .isInstanceOf(IllegalStateException.class);

        // Arrange
        jdbc.update("UPDATE command_kit_execution SET fingerprint = 'unsupported'");

        // Act & Assert
        assertThatThrownBy(() -> store.execute(request, receipt(), this::unexpected))
                .isInstanceOf(IdempotencyConflictException.class);
    }

    @Test
    void expiresOnlyCompletedEntriesBeforeTheCutoff() {
        // Act & Assert
        verifyExpiry(() -> jdbc.queryForObject("SELECT completed_at FROM command_kit_execution",
                        java.sql.Timestamp.class).toInstant(),
                cutoff -> store.deleteCompletedBefore(cutoff, 1));
    }

    @Test
    void cleanupSkipsActiveAndLockedRowsAndAllowsReuseOnlyAfterDeletion() throws Exception {
        // Arrange
        var clock = Clock.fixed(Instant.parse("2030-01-01T00:00:00Z"), ZoneOffset.UTC);
        var request = submission(FIRST);
        var cutoff = clock.instant();
        var tenant = IdempotencyScope.of("tenant");

        try (var worker = Executors.newSingleThreadExecutor()) {
            // Act & Assert
            new TransactionTemplate(manager).executeWithoutResult(status -> {
                store.execute(request, receipt(), () -> {
                    assertThat(store.deleteCompletedBefore(cutoff, 1)).isZero();

                    return "active";
                });
                jdbc.update("UPDATE command_kit_execution SET completed_at = ?", java.sql.Timestamp.from(cutoff));
            });
            assertThat(store.deleteCompletedBefore(cutoff, 1)).isZero();

            // Arrange
            store.executeScoped(tenant, request, receipt(), () -> "tenant");
            jdbc.update("UPDATE command_kit_execution SET completed_at = '2029-01-01'");

            // Act & Assert
            new TransactionTemplate(manager).executeWithoutResult(status -> {
                assertThat(store.execute(request, receipt(), this::unexpected).replayed()).isTrue();
                var cleanup = worker.submit(() -> store.deleteCompletedBefore(cutoff, 2));
                try {
                    assertThat(cleanup.get(5, TimeUnit.SECONDS)).isOne();
                } catch (Exception exception) {
                    throw new AssertionError(exception);
                }
            });
        }

        // Act & Assert
        assertThat(store.execute(request, receipt(), this::unexpected).replayed()).isTrue();
        assertThat(store.deleteCompletedBefore(cutoff, 1)).isOne();
        assertThat(store.execute(submission("new"), receipt(), () -> "new").replayed()).isFalse();
    }

    ////////////////////
    // HELPER METHODS
    ////////////////////

    private void awaitBlockedReservation() {
        var deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(4);
        do {
            var blocked = jdbc.queryForObject("""
                    SELECT EXISTS (
                        SELECT 1 FROM pg_stat_activity
                        WHERE pg_backend_pid() = ANY(pg_blocking_pids(pid))
                    )
                    """, Boolean.class);
            if (Boolean.TRUE.equals(blocked)) {
                return;
            }
        } while (System.nanoTime() < deadline);

        throw new AssertionError("The contender never waited for the owner");
    }

    private ResultActions submit(String type, String data, UUID retryKey) throws Exception {
        return mvc.perform(post(COMMANDS_PATH).contextPath(CONTEXT_PATH).contentType(MediaType.APPLICATION_JSON).content("""
                {"type":"%s","data":%s,"idempotencyId":"%s"}
                """.formatted(type, data, retryKey)));
    }

    private CommandReceipt receipt() {
        return new CommandReceipt(CommandId.random(), key, "write", Instant.now());
    }

    private String unexpected() {
        throw new AssertionError("The handler must not run");
    }

    private <R> void verifyReplayAndConflict(PostgresExecutionStore formats, Command<R> command, R result) {
        var retryKey = new IdempotencyKey(UUID.randomUUID());
        var request = new CommandSubmission<>(command, "test", retryKey, CommandFingerprinter.SHA256.fingerprint("{}"));
        var original = new CommandReceipt(CommandId.random(), retryKey, "test", Instant.now());
        var candidate = new CommandReceipt(CommandId.random(), retryKey, "test", Instant.now());

        formats.execute(request, original, () -> result);
        var replay = formats.execute(request, candidate, () -> {
            throw new AssertionError("Unexpected second invocation");
        });

        assertThat(replay.replayed()).isTrue();
        assertThat(replay.receipt()).isEqualTo(original);
        assertThat(replay.result()).isEqualTo(result);

        var changedInput = new CommandSubmission<>(command, request.type(), retryKey,
                CommandFingerprinter.SHA256.fingerprint("changed"));
        var changedType = new CommandSubmission<>(command, "other", retryKey, request.fingerprint());
        var otherReceipt = new CommandReceipt(CommandId.random(), retryKey, changedType.type(), Instant.now());

        assertThatThrownBy(() -> formats.execute(changedInput, candidate, () -> result))
                .isInstanceOf(IdempotencyConflictException.class);
        assertThatThrownBy(() -> formats.execute(changedType, otherReceipt, () -> result))
                .isInstanceOf(IdempotencyConflictException.class);
    }
}
