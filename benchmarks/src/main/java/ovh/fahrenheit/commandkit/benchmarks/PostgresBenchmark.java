package ovh.fahrenheit.commandkit.benchmarks;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.flywaydb.core.Flyway;
import org.jooq.SQLDialect;
import org.jooq.impl.DSL;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.TearDown;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.TransactionAwareDataSourceProxy;
import org.testcontainers.postgresql.PostgreSQLContainer;
import ovh.fahrenheit.commandkit.benchmarks.PipelineBenchmark.Echo;
import ovh.fahrenheit.commandkit.core.CommandExecution;
import ovh.fahrenheit.commandkit.example.postgresql.PostgresExecutionStore;
import ovh.fahrenheit.commandkit.example.postgresql.ResultFormat;

import static java.nio.charset.StandardCharsets.UTF_8;

@State(Scope.Thread)
public class PostgresBenchmark {

    private final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18")
            .withCommand("postgres", "-c", "fsync=on", "-c", "synchronous_commit=on");

    private HikariDataSource pool;

    private StoreTrial trial;

    @Setup
    public void setup() {
        postgres.start();
        try {
            var config = new HikariConfig();
            config.setJdbcUrl(postgres.getJdbcUrl());
            config.setUsername(postgres.getUsername());
            config.setPassword(postgres.getPassword());
            config.setMaximumPoolSize(1);
            pool = new HikariDataSource(config);
            Flyway.configure().dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                    .load().migrate();

            var sql = DSL.using(new TransactionAwareDataSourceProxy(pool), SQLDialect.POSTGRES);
            var format = new ResultFormat<>(Echo.class, "text", 1,
                    value -> value.getBytes(UTF_8), bytes -> new String(bytes, UTF_8));
            var store = new PostgresExecutionStore(sql, new DataSourceTransactionManager(pool), format);
            trial = new StoreTrial(store);
        } catch (RuntimeException | Error failure) {
            close();
            throw failure;
        }
    }

    @Benchmark
    public CommandExecution<String> fresh() {
        return trial.fresh();
    }

    @Benchmark
    public CommandExecution<String> replay() {
        return trial.replay();
    }

    @TearDown
    public void close() {
        try {
            if (pool != null) {
                pool.close();
            }
        } finally {
            postgres.stop();
        }
    }
}
