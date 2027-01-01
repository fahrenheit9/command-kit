package ovh.fahrenheit.commandkit.spring;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabase;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;
import org.springframework.transaction.UnexpectedRollbackException;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import ovh.fahrenheit.commandkit.core.Command;
import ovh.fahrenheit.commandkit.core.CommandAuthorizer;
import ovh.fahrenheit.commandkit.core.CommandBus;
import ovh.fahrenheit.commandkit.core.CommandExecution;
import ovh.fahrenheit.commandkit.core.CommandExecutionStore;
import ovh.fahrenheit.commandkit.core.CommandFailureClassifier;
import ovh.fahrenheit.commandkit.core.CommandGateway;
import ovh.fahrenheit.commandkit.core.CommandHandler;
import ovh.fahrenheit.commandkit.core.CommandId;
import ovh.fahrenheit.commandkit.core.CommandObservation;
import ovh.fahrenheit.commandkit.core.CommandObservation.Stage;
import ovh.fahrenheit.commandkit.core.CommandReceipt;
import ovh.fahrenheit.commandkit.core.CommandSubmission;
import ovh.fahrenheit.commandkit.core.IdempotencyConflictException;
import ovh.fahrenheit.commandkit.store.testkit.ExecutionStoreContract;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TransactionalExecutionTest extends ExecutionStoreContract {

    enum Failure {
        RESERVATION, BUSINESS_WRITE, RESULT_WRITE, BEFORE_COMMIT, AFTER_COMMIT
    }

    private final EmbeddedDatabase database = new EmbeddedDatabaseBuilder()
            .generateUniqueName(true).setType(EmbeddedDatabaseType.H2).build();

    private final JdbcTemplate jdbc = new JdbcTemplate(database);

    private final DataSourceTransactionManager manager = new DataSourceTransactionManager(database);

    private final AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext();

    private CommandBus bus;

    private Failure failure;

    @BeforeEach
    void start() {
        jdbc.execute("create table effects (message varchar)");
        jdbc.execute("""
                create table executions (
                    retry_key uuid primary key, command_id uuid, accepted varchar,
                    kind varchar, fingerprint varchar, response varchar
                )
                """);
        jdbc.update("insert into executions (retry_key) values (?)", key.value());

        context.register(Transactions.class, WriteApplicationService.class);
        context.registerBean(DataSourceTransactionManager.class, () -> manager);
        context.registerBean(JdbcTemplate.class, () -> jdbc);
        context.refresh();
        bus = context.getBean(CommandBus.class);
    }

    @AfterEach
    void close() {
        context.close();
        database.shutdown();
    }

    @Override
    protected CommandExecutionStore newStore(Runnable beforeReservation) {
        return new TestStore(beforeReservation);
    }

    @Override
    protected int committedEffects() {
        return jdbc.queryForObject("select count(*) from effects", Integer.class);
    }

    @Override
    protected void writeEffect(String text) {
        jdbc.update("insert into effects values (?)", text);
    }

    @ParameterizedTest
    @EnumSource(Failure.class)
    void retryResolvesAnInterruptedAttemptFromCommittedState(Failure point) {
        // Arrange
        var first = gateway(bus);
        var request = submission("first");
        failure = point;

        // Act & Assert
        assertThatThrownBy(() -> first.execute(request)).hasMessage(point.name());
        boolean committed = point == Failure.AFTER_COMMIT;
        assertThat(committedEffects()).isEqualTo(committed ? 1 : 0);
        assertThat(receipts()).isEqualTo(committed ? 1 : 0);

        // Arrange
        failure = null;

        // Act
        var retry = gateway(bus).execute(request);

        // Assert
        assertThat(retry.replayed()).isEqualTo(committed);
        assertThat(retry.result()).isEqualTo("first");
        assertThat(committedEffects()).isOne();
        assertThat(receipts()).isOne();
    }

    @Test
    void retriesReportDistinctAttemptsAndOnlyOneDispatch() {
        // Arrange
        var events = new ArrayList<CommandObservation>();
        var calls = new AtomicInteger();
        var gateway = CommandGateway.builder(bus)
                .authorizer(CommandAuthorizer.PERMIT_ALL)
                .executionStore(newStore(() -> { }))
                .clock(clock())
                .observer(events::add)
                .failureClassifier(CommandFailureClassifier.DEFAULT)
                .auditExtractor(command -> Map.of("selection", Integer.toString(calls.incrementAndGet())))
                .build();

        // Act
        var first = gateway.execute(submission("first"));
        gateway.execute(submission("first"));

        // Assert
        assertThat(events).extracting(CommandObservation::stage).containsExactly(
                Stage.SUBMITTED, Stage.DISPATCHING, Stage.RETURNED, Stage.SUBMITTED, Stage.REPLAYED);
        assertThat(events.getLast().executionId()).isEqualTo(first.receipt().commandId());
        assertThat(events.get(2).auditAttributes()).containsEntry("selection", "1");
        assertThat(events.getLast().auditAttributes()).containsEntry("selection", "2");
        assertThat(events.getLast().attemptId()).isEqualTo(events.get(3).attemptId())
                .isNotEqualTo(first.receipt().commandId());

        // Arrange
        events.clear();

        // Act & Assert
        assertThatThrownBy(() -> gateway.execute(submission("changed")))
                .isInstanceOf(IdempotencyConflictException.class);
        assertThat(events).extracting(CommandObservation::stage).containsExactly(Stage.SUBMITTED, Stage.FAILED);
        assertThat(events.getLast().failure()).isEqualTo(CommandObservation.Failure.CONFLICT);
        assertThat(committedEffects()).isOne();
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void hostConfirmsEffectsOnlyAfterOuterCommit(boolean rollback) {
        // Arrange
        var returned = new ArrayList<CommandId>();
        var committed = new ArrayList<CommandId>();
        var gateway = CommandGateway.builder(bus)
                .authorizer(CommandAuthorizer.PERMIT_ALL)
                .executionStore(newStore(() -> { }))
                .clock(clock())
                .observer(event -> {
                    if (event.stage() == Stage.RETURNED) {
                        returned.add(event.executionId());
                        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                            @Override
                            public void afterCommit() {
                                committed.add(event.executionId());
                            }
                        });
                    }
                })
                .build();

        // Act
        new TransactionTemplate(manager).executeWithoutResult(status -> {
            var result = gateway.execute(submission("first"));
            if (rollback) {
                status.setRollbackOnly();
            }

            // Assert
            assertThat(returned).containsExactly(result.receipt().commandId());
            assertThat(committed).isEmpty();
        });

        // Assert
        assertThat(committed).hasSize(rollback ? 0 : 1);
        assertThat(committedEffects()).isEqualTo(committed.size());
    }

    @Test
    void outerRollbackDiscardsTheReceiptAndBusinessWrite() {
        // Arrange
        var gateway = gateway(bus);

        // Act
        new TransactionTemplate(manager).executeWithoutResult(status -> {
            gateway.execute(submission("first"));
            status.setRollbackOnly();
        });

        // Assert
        assertThat(committedEffects()).isZero();
        assertThat(receipts()).isZero();
    }

    @Test
    void caughtHandlerFailureStillMarksTheSharedTransactionForRollback() {
        // Arrange
        var transaction = new TransactionTemplate(manager);

        // Act & Assert
        assertThatThrownBy(() -> transaction.executeWithoutResult(status -> {
            writeEffect("parent");
            assertThatThrownBy(() -> bus.dispatch(new Write("fail"))).hasMessage("Child failed");
        })).isInstanceOf(UnexpectedRollbackException.class);
        assertThat(committedEffects()).isZero();
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void nestedDispatchSharesTheParentTransaction(boolean direct) {
        // Arrange
        var parent = CommandBus.builder().register(Write.class, command -> {
            writeEffect("parent");
            var child = new Write(command.text());
            if (direct) {
                return bus.dispatch(child);
            }

            return gateway(bus).execute(new CommandSubmission<>(child, "write")).result();
        }).build();
        var gateway = gateway(parent);

        // Act & Assert
        assertThatThrownBy(() -> gateway.execute(submission("fail"))).hasMessage("Child failed");
        assertThat(committedEffects()).isZero();
        assertThat(receipts()).isZero();

        // Act
        var result = gateway.execute(submission("success"));

        // Assert
        assertThat(result.result()).isEqualTo("success");
        assertThat(committedEffects()).isEqualTo(2);
        assertThat(receipts()).isOne();
    }

    @Test
    void independentHandlerCommitSurvivesParentRollback() {
        // Arrange
        var transaction = new TransactionTemplate(manager);

        // Act
        transaction.executeWithoutResult(status -> {
            writeEffect("parent");
            bus.dispatch(new IndependentWrite(false));
            status.setRollbackOnly();
        });

        // Assert
        assertThat(jdbc.queryForList("select message from effects", String.class)).containsExactly("independent");
    }

    @Test
    void caughtIndependentHandlerFailureAllowsParentCommit() {
        // Arrange
        var transaction = new TransactionTemplate(manager);

        // Act
        transaction.executeWithoutResult(status -> {
            writeEffect("parent");

            // Act & Assert
            assertThatThrownBy(() -> bus.dispatch(new IndependentWrite(true)))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessage("Independent write failed");
        });

        // Assert
        assertThat(jdbc.queryForList("select message from effects", String.class)).containsExactly("parent");
    }

    record IndependentWrite(boolean fail) implements Command<Void> {
    }

    @Configuration(proxyBeanMethods = false)
    @EnableTransactionManagement
    @EnableCommandKit
    static class Transactions {
    }

    static class WriteApplicationService {

        private final JdbcTemplate jdbc;

        WriteApplicationService(JdbcTemplate jdbc) {
            this.jdbc = jdbc;
        }

        @Transactional(propagation = Propagation.REQUIRES_NEW)
        @CommandHandler
        public void independent(IndependentWrite command) {
            jdbc.update("insert into effects values ('independent')");

            if (command.fail()) {
                throw new IllegalStateException("Independent write failed");
            }
        }

        @Transactional
        @CommandHandler
        public String write(Write command) {
            jdbc.update("insert into effects values (?)", command.text());
            if ("fail".equals(command.text())) {
                throw new IllegalStateException("Child failed");
            }

            return command.text();
        }
    }

    // Only the preallocated test key and String results are supported.
    private class TestStore implements CommandExecutionStore {

        private final Runnable beforeReservation;

        TestStore(Runnable beforeReservation) {
            this.beforeReservation = beforeReservation;
        }

        @Override
        public <R> CommandExecution<R> execute(CommandSubmission<R> request, CommandReceipt candidate,
                                               Supplier<R> handler) {
            return new TransactionTemplate(manager).execute(status -> {
                beforeReservation.run();
                var keyValue = request.idempotencyKey().value();
                CommandExecution<R> stored = jdbc.queryForObject(
                        "select * from executions where retry_key = ? for update", (row, index) -> {
                            var id = row.getObject("command_id", UUID.class);
                            if (id == null) {
                                return null;
                            }

                            if (!request.type().equals(row.getString("kind"))
                                    || !request.fingerprint().value().equals(row.getString("fingerprint"))) {
                                throw new IdempotencyConflictException();
                            }

                            var receipt = new CommandReceipt(new CommandId(id), request.idempotencyKey(),
                                    request.type(), Instant.parse(row.getString("accepted")));
                            @SuppressWarnings("unchecked")
                            var result = (R) row.getString("response");

                            return new CommandExecution<>(receipt, result, true);
                        }, keyValue);
                if (stored != null) {
                    return stored;
                }

                interruptAt(Failure.RESERVATION);
                var result = handler.get();
                interruptAt(Failure.BUSINESS_WRITE);

                jdbc.update("""
                        update executions set command_id = ?, accepted = ?, kind = ?, fingerprint = ?,
                        response = ? where retry_key = ?
                        """, candidate.commandId().value(), candidate.acceptedAt().toString(),
                        request.type(), request.fingerprint().value(), result, keyValue);
                interruptAt(Failure.RESULT_WRITE);

                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    @Override
                    public void beforeCommit(boolean readOnly) {
                        interruptAt(Failure.BEFORE_COMMIT);
                    }

                    @Override
                    public void afterCommit() {
                        interruptAt(Failure.AFTER_COMMIT);
                    }
                });

                return new CommandExecution<>(candidate, result);
            });
        }
    }

    ////////////////////
    // HELPER METHODS
    ////////////////////

    private int receipts() {
        return jdbc.queryForObject("select count(command_id) from executions", Integer.class);
    }

    private void interruptAt(Failure point) {
        if (failure == point) {
            throw new IllegalStateException(point.name());
        }
    }
}
