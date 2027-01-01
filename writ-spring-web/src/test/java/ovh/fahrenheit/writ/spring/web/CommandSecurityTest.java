package ovh.fahrenheit.writ.spring.web;

import ovh.fahrenheit.writ.spring.CommandAccessDeniedException;
import ovh.fahrenheit.writ.spring.CommandAuthorize;
import ovh.fahrenheit.writ.spring.CommandHandlerScanner;
import ovh.fahrenheit.writ.spring.SpringSecurityIdempotencyScopeResolver;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import ovh.fahrenheit.writ.core.*;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static ovh.fahrenheit.writ.spring.web.HttpTestContract.COMMANDS_PATH;
import static ovh.fahrenheit.writ.spring.web.HttpTestContract.COMMAND_ID_HEADER;
import static ovh.fahrenheit.writ.spring.web.HttpTestContract.REPLAY_HEADER;

class CommandSecurityTest {

    private static final String AUTHENTICATION_PROPERTY = "writ.security.require-authentication";

    private static final String REQUIRE_AUTHENTICATION = AUTHENTICATION_PROPERTY + "=true";

    private static final String OPEN_TYPE = "open";

    private static final String OPEN_ALIAS = "open.v1";

    private static final String OPEN_RESULT = "public";

    private static final String USERNAME = "Alice";

    private static final String ALLOWED_TENANT = "north";

    private static final String READ_TYPE = "read";

    private static final String FIRST_SECRET = "secret-1";

    private static final String READER_ROLE = "ROLE_READER";

    private static final String OTHER_ROLE = "OTHER";

    private final ApplicationContextRunner context = new ApplicationContextRunner()
            .withUserConfiguration(Web.class)
            .withBean(ObjectMapper.class, ObjectMapper::new)
            .withBean(CommandTypeRegistry.class, () -> new CommandTypeRegistry(Map.of(READ_TYPE, Read.class)))
            .withBean("permissions", Permissions.class)
            .withBean(Store.class)
            .withBean(IdempotencyScopeResolver.class, SpringSecurityIdempotencyScopeResolver::byPrincipal);

    @AfterEach
    void clearAuthentication() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void primaryDispatchOnlyDecoratorCannotBypassAuthorization() {
        // Arrange
        context.withBean(Service.class).withUserConfiguration(PrimaryDecorator.class).run(application -> {
            var gateway = application.getBean(CommandGateway.class);
            var submission = new CommandSubmission<>(new Read(ALLOWED_TENANT), READ_TYPE,
                    new IdempotencyKey(UUID.randomUUID()), CommandFingerprinter.SHA256.fingerprint(ALLOWED_TENANT));
            login(USERNAME, READER_ROLE);

            // Act
            var first = gateway.execute(submission);

            // Assert
            assertThat(first.result()).isEqualTo(FIRST_SECRET);

            // Arrange
            login(USERNAME, OTHER_ROLE);

            // Act & Assert
            assertThatThrownBy(() -> gateway.execute(submission)).isInstanceOf(CommandAccessDeniedException.class);

            // Assert
            assertThat(application.getBean(Store.class).lookups).isOne();
        });
    }

    @Test
    void manuallyWiredGatewayChecksScannerRulesBeforeReadingStoredResults() {
        // Arrange
        context.withBean(Service.class).withUserConfiguration(PrimaryDecorator.class).run(application -> {
            var scanner = application.getBean(CommandHandlerScanner.class);
            var store = application.getBean(Store.class);
            var gateway = CommandGateway.builder(application.getBean(CommandBus.class))
                    .authorizer(scanner::authorize)
                    .executionStore(store)
                    .clock(Clock.systemUTC())
                    .build();
            var submission = new CommandSubmission<>(new Read(ALLOWED_TENANT), READ_TYPE,
                    new IdempotencyKey(UUID.randomUUID()), CommandFingerprinter.SHA256.fingerprint(ALLOWED_TENANT));
            login(USERNAME, READER_ROLE);

            // Act
            var first = gateway.execute(submission);
            var replay = gateway.execute(submission);

            // Assert
            assertThat(replay).isEqualTo(first.asReplay());
            assertThat(application.getBean(Permissions.class).checks).isEqualTo(2);

            // Arrange
            login(USERNAME, OTHER_ROLE);

            // Act & Assert
            assertThatThrownBy(() -> gateway.execute(submission)).isInstanceOf(CommandAccessDeniedException.class);

            // Assert
            assertThat(store.lookups).isEqualTo(2);
        });
    }

    @Test
    void checksEveryHttpAttemptBeforeLookupAndDoesNotLeakDeniedResults() {
        // Arrange
        context.withUserConfiguration(NestedDecorators.class).withBean(Service.class).run(application -> {
            var mvc = MockMvcBuilders.standaloneSetup(application.getBean(CommandController.class))
                    .setControllerAdvice(application.getBean(CommandHttpAdvice.class)).build();
            var store = application.getBean(Store.class);
            var request = post(COMMANDS_PATH).contentType(MediaType.APPLICATION_JSON).content("""
                    {"type":"read","data":{"tenant":"north"},"idempotencyId":"8b4de272-376f-4bbd-a6ce-5adb09de7c47"}
                    """);

            // Act & Assert
            mvc.perform(request).andExpect(status().isUnauthorized())
                    .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(header().doesNotExist(COMMAND_ID_HEADER));

            // Arrange
            login(USERNAME, READER_ROLE);

            // Act & Assert
            mvc.perform(request).andExpect(status().isOk()).andExpect(content().string(FIRST_SECRET));
            mvc.perform(request).andExpect(status().isOk()).andExpect(content().string(FIRST_SECRET))
                    .andExpect(header().string(REPLAY_HEADER, "true"));

            // Arrange
            login(USERNAME, OTHER_ROLE);

            // Act & Assert
            mvc.perform(request).andExpect(status().isForbidden())
                    .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(header().doesNotExist(REPLAY_HEADER));

            // Assert
            assertThat(store.lookups).isEqualTo(2);
            assertThat(application.getBean(Permissions.class).checks).isEqualTo(2);
        });
    }

    @Test
    void gatewaySeparatesPrincipalsAndRechecksTenantAndRevokedRights() {
        // Arrange
        context.withBean(Service.class).run(application -> {
            var gateway = application.getBean(CommandGateway.class);
            var key = new IdempotencyKey(UUID.randomUUID());
            var submission = new CommandSubmission<>(new Read(ALLOWED_TENANT), READ_TYPE, key,
                    CommandFingerprinter.SHA256.fingerprint(ALLOWED_TENANT));
            login(USERNAME, READER_ROLE);

            // Act
            var first = gateway.execute(submission);
            var replay = gateway.execute(submission);

            // Assert
            assertThat(replay).isEqualTo(first.asReplay());

            // Arrange
            login("Bob", READER_ROLE);

            // Act
            var other = gateway.execute(submission);

            // Assert
            assertThat(other.replayed()).isFalse();
            assertThat(other.result()).isEqualTo("secret-2");

            // Act & Assert
            assertThatThrownBy(() -> gateway.execute(new CommandSubmission<>(new Read("south"), READ_TYPE, key,
                    CommandFingerprinter.SHA256.fingerprint("south"))))
                    .isInstanceOf(CommandAccessDeniedException.class);

            // Arrange
            login(USERNAME, OTHER_ROLE);

            // Act & Assert
            assertThatThrownBy(() -> gateway.execute(submission)).isInstanceOf(CommandAccessDeniedException.class);

            // Assert
            assertThat(application.getBean(Store.class).lookups).isEqualTo(3);
        });
    }

    @Test
    void directDispatchEnforcesRulesAndLeavesPublicCommandsOpen() {
        // Arrange
        context.withUserConfiguration(NestedDecorators.class).withBean(Service.class).run(application -> {
            var bus = application.getBean(CommandBus.class);

            // Act & Assert
            assertThat(bus.dispatch(new Public())).isEqualTo(OPEN_RESULT);
            assertThatThrownBy(() -> bus.dispatch(new Read(ALLOWED_TENANT))).isInstanceOf(CommandAccessDeniedException.class);

            // Arrange
            login(USERNAME, READER_ROLE);

            // Act & Assert
            assertThat(bus.dispatch(new Read(ALLOWED_TENANT))).isEqualTo(FIRST_SECRET);
        });
    }

    @Test
    void authenticationDefaultProtectsInternalDispatchAndPreservesExplicitRules() {
        // Arrange
        var secured = context.withPropertyValues(REQUIRE_AUTHENTICATION).withBean(Service.class);

        secured.run(application -> {
            var bus = application.getBean(CommandBus.class);
            var gateway = application.getBean(CommandGateway.class);
            var submission = new CommandSubmission<>(new Public(), OPEN_TYPE);

            // Act & Assert
            assertThatThrownBy(() -> bus.dispatch(new Public()))
                    .isInstanceOfSatisfying(CommandAccessDeniedException.class,
                            denied -> assertThat(denied.authenticationRequired()).isTrue());
            assertThatThrownBy(() -> gateway.execute(submission)).isInstanceOf(CommandAccessDeniedException.class);

            // Arrange
            login(USERNAME, OTHER_ROLE);

            // Act & Assert
            assertThat(bus.dispatch(new Public())).isEqualTo(OPEN_RESULT);
            assertThat(gateway.execute(submission).result()).isEqualTo(OPEN_RESULT);
            assertThatThrownBy(() -> bus.dispatch(new Read(ALLOWED_TENANT)))
                    .isInstanceOfSatisfying(CommandAccessDeniedException.class,
                            denied -> assertThat(denied.authenticationRequired()).isFalse());

            // Arrange
            login(USERNAME, READER_ROLE);

            // Act & Assert
            assertThat(bus.dispatch(new Read(ALLOWED_TENANT))).isEqualTo(FIRST_SECRET);
        });
    }

    @Test
    void aliasesRecheckAuthenticationAndHostPolicyBeforeReplay() {
        // Arrange
        var blocked = new AtomicBoolean();
        var checks = new AtomicInteger();
        CommandAuthorizer host = command -> {
            checks.incrementAndGet();
            if (blocked.get()) {
                throw new CommandAccessDeniedException(false);
            }
        };
        var registry = CommandTypeRegistry.builder().register(OPEN_TYPE, Public.class, OPEN_ALIAS).build();
        var secured = new ApplicationContextRunner().withUserConfiguration(Web.class)
                .withPropertyValues(REQUIRE_AUTHENTICATION)
                .withBean(ObjectMapper.class, ObjectMapper::new)
                .withBean(CommandTypeRegistry.class, () -> registry)
                .withBean(CommandAuthorizer.class, () -> host)
                .withBean(Service.class)
                .withBean(Store.class);

        secured.run(application -> {
            var mvc = MockMvcBuilders.standaloneSetup(application.getBean(CommandController.class))
                    .setControllerAdvice(application.getBean(CommandHttpAdvice.class)).build();
            var store = application.getBean(Store.class);
            var key = UUID.randomUUID();
            var body = """
                    {"type":"%s","data":{},"idempotencyId":"%s"}
                    """;
            var original = post(COMMANDS_PATH).contentType(MediaType.APPLICATION_JSON)
                    .content(body.formatted(OPEN_TYPE, key));
            var alias = post(COMMANDS_PATH).contentType(MediaType.APPLICATION_JSON)
                    .content(body.formatted(OPEN_ALIAS, key));
            login(USERNAME, OTHER_ROLE);

            // Act & Assert
            mvc.perform(original).andExpect(status().isOk()).andExpect(header().string(REPLAY_HEADER, "false"));
            mvc.perform(alias).andExpect(status().isOk()).andExpect(header().string(REPLAY_HEADER, "true"));

            // Arrange
            blocked.set(true);

            // Act & Assert
            mvc.perform(alias).andExpect(status().isForbidden()).andExpect(header().doesNotExist(COMMAND_ID_HEADER));

            // Arrange
            blocked.set(false);
            SecurityContextHolder.clearContext();

            // Act & Assert
            mvc.perform(original).andExpect(status().isUnauthorized()).andExpect(header().doesNotExist(REPLAY_HEADER));

            // Arrange
            loginAnonymously();

            // Act & Assert
            mvc.perform(alias).andExpect(status().isUnauthorized()).andExpect(header().doesNotExist(COMMAND_ID_HEADER));

            // Assert
            assertThat(store.lookups).isEqualTo(2);
            assertThat(checks).hasValue(5);
        });
    }

    @Test
    void invalidAuthenticationSettingFailsStartup() {
        // Arrange
        var invalid = context.withPropertyValues(AUTHENTICATION_PROPERTY + "=sometimes");

        // Act
        invalid.run(application -> {
            // Assert
            assertThat(application).hasFailed();
            assertThat(application.getStartupFailure())
                    .hasStackTraceContaining(AUTHENTICATION_PROPERTY + " must be true or false");
        });
    }

    @Test
    void removedHandlerCannotExposeAnOldResult() {
        // Arrange
        context.run(application -> {
            var gateway = application.getBean(CommandGateway.class);
            var submission = new CommandSubmission<>(new Read(ALLOWED_TENANT), READ_TYPE,
                    new IdempotencyKey(UUID.randomUUID()), CommandFingerprinter.SHA256.fingerprint(ALLOWED_TENANT));
            login(USERNAME, READER_ROLE);

            // Act & Assert
            assertThatThrownBy(() -> gateway.execute(submission)).isInstanceOf(CommandHandlerNotFoundException.class);

            // Assert
            assertThat(application.getBean(Store.class).lookups).isZero();
        });
    }

    @Test
    void sharedHostPolicyChecksEachNestedCommandBeforeItsHandlerRule() {
        // Arrange
        var checked = new ArrayList<Command<?>>();
        var denied = new CommandAccessDeniedException(false);
        CommandAuthorizer host = command -> {
            checked.add(command);
            if (command instanceof Read) {
                throw denied;
            }
        };
        var secured = context.withBean(Service.class).withBean(ParentService.class)
                .withBean(CommandAuthorizer.class, () -> host);
        login(USERNAME, READER_ROLE);

        secured.run(application -> {
            var gateway = application.getBean(CommandGateway.class);
            var parent = new Parent();

            // Act & Assert
            assertThatThrownBy(() -> gateway.execute(new CommandSubmission<>(parent, "parent"))).isSameAs(denied);

            // Assert
            assertThat(checked).containsExactly(parent, new Read(ALLOWED_TENANT));
            assertThat(application.getBean(Permissions.class).checks).isZero();
            assertThat(application.getBean(Service.class).calls).isZero();
        });
    }

    @Test
    void nestedDispatchChecksItsOwnRule() {
        // Arrange
        context.withBean(Service.class).withBean(ParentService.class).run(application -> {
            var bus = application.getBean(CommandBus.class);

            // Act & Assert
            assertThatThrownBy(() -> bus.dispatch(new Parent())).isInstanceOf(CommandAccessDeniedException.class);

            // Assert
            assertThat(application.getBean(Service.class).calls).isZero();
        });
    }

    @Test
    void rejectsAnonymousScopeEvenForPublicCommands() {
        // Arrange
        var resolver = SpringSecurityIdempotencyScopeResolver.byPrincipal();
        loginAnonymously();

        // Act & Assert
        assertThatThrownBy(resolver::resolve).isInstanceOf(CommandAccessDeniedException.class);
    }

    @Test
    void refusesProtectedHandlersWithoutSecurity() {
        // Arrange
        var filtered = context.withBean(Service.class).withClassLoader(new FilteredClassLoader("org.springframework.security"));

        // Act
        filtered.run(application -> {
            // Assert
            assertThat(application).hasFailed();
            assertThat(application.getStartupFailure()).hasStackTraceContaining("@CommandAuthorize requires");
        });
    }

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void warnsForGlobalKeysWithSecurity(CapturedOutput output) {
        // Arrange
        var global = new ApplicationContextRunner().withUserConfiguration(Web.class)
                .withBean(ObjectMapper.class, ObjectMapper::new)
                .withBean(CommandTypeRegistry.class, () -> new CommandTypeRegistry(Map.of()))
                .withBean(Store.class);

        // Act
        global.run(application -> {
            // Assert
            assertThat(application).hasNotFailed();
            assertThat(output).contains("Global idempotency with Spring Security");
        });
    }

    @Test
    void customGatewayPolicyAndHandlerPolicyBothApply() {
        // Arrange
        var blocked = new AtomicBoolean();
        CommandAuthorizer host = command -> {
            if (blocked.get()) {
                throw new CommandAccessDeniedException(false);
            }
        };
        var decorated = context.withUserConfiguration(NestedDecorators.class)
                .withBean(Service.class).withBean(CommandAuthorizer.class, () -> host);

        decorated.run(application -> {
            var gateway = application.getBean(CommandGateway.class);

            var store = application.getBean(Store.class);
            var submission = new CommandSubmission<>(new Read(ALLOWED_TENANT), READ_TYPE,
                    new IdempotencyKey(UUID.randomUUID()), CommandFingerprinter.SHA256.fingerprint(ALLOWED_TENANT));
            login(USERNAME, OTHER_ROLE);

            // Act & Assert
            assertThatThrownBy(() -> gateway.execute(submission)).isInstanceOf(CommandAccessDeniedException.class);

            // Assert
            assertThat(store.lookups).isZero();

            // Arrange
            login(USERNAME, READER_ROLE);

            // Act
            var execution = gateway.execute(submission);

            // Assert
            assertThat(execution.result()).isEqualTo(FIRST_SECRET);
            assertThat(application.getBean(Permissions.class).checks).isOne();
            assertThat(store.lookups).isOne();

            // Arrange
            blocked.set(true);

            // Act & Assert
            assertThatThrownBy(() -> gateway.execute(submission)).isInstanceOf(CommandAccessDeniedException.class);
            assertThatThrownBy(() -> gateway.execute(new CommandSubmission<>(new Public(), OPEN_TYPE)))
                    .isInstanceOf(CommandAccessDeniedException.class);

            // Assert
            assertThat(store.lookups).isOne();
        });
    }

    @Test
    void rejectsMalformedRulesAtStartup() {
        // Act
        context.withBean(Broken.class).run(application -> {
            // Assert
            assertThat(application).hasFailed();
            assertThat(application.getStartupFailure()).hasStackTraceContaining("SpelParseException");
        });
    }

    static class PrimaryDecorator {

        @Bean
        @Primary
        CommandBus decorated(CommandHandlerScanner delegate) {
            return delegate::dispatch;
        }
    }

    static class NestedDecorators {

        @Bean
        @Primary
        CommandBus decorated(CommandHandlerScanner delegate) {
            CommandBus inner = delegate::dispatch;

            return inner::dispatch;
        }
    }

    @EnableWritWeb
    static class Web {
    }

    record Read(String tenant) implements Command<String> {
    }

    record Public() implements Command<String> {
    }

    static class Permissions {

        int checks;

        public boolean allows(String tenant) {
            checks++;

            return ALLOWED_TENANT.equals(tenant);
        }
    }

    record Parent() implements Command<String> {
    }

    record ParentService(CommandBus bus) {

        @CommandHandler
        public String parent(Parent command) {
            return bus.dispatch(new Read(ALLOWED_TENANT));
        }
    }

    static class Service {

        int calls;

        @CommandHandler
        @CommandAuthorize("hasRole('READER') and @permissions.allows(#command.tenant)")
        public String read(Read command) {
            return "secret-" + ++calls;
        }

        @CommandHandler
        public String open(Public command) {
            return OPEN_RESULT;
        }
    }

    static class Broken {

        @CommandHandler
        @CommandAuthorize("hasRole(")
        public String read(Read command) {
            return "unreachable";
        }
    }

    static class Store implements ScopedCommandExecutionStore {

        record Key(IdempotencyScope scope, IdempotencyKey key) {
        }

        final Map<Key, CommandExecution<?>> entries = new HashMap<>();

        int lookups;

        @Override
        @SuppressWarnings("unchecked")
        public <R> CommandExecution<R> executeScoped(IdempotencyScope scope, CommandSubmission<R> submission,
                                                     CommandReceipt candidate, Supplier<R> handler) {
            lookups++;
            var key = new Key(scope, submission.idempotencyKey());
            var stored = entries.get(key);

            if (stored != null) {
                return (CommandExecution<R>) stored.asReplay();
            }

            var execution = new CommandExecution<>(candidate, handler.get());
            entries.put(key, execution);

            return execution;
        }
    }

    ////////////////////
    // HELPER METHODS
    ////////////////////

    private void loginAnonymously() {
        SecurityContextHolder.getContext().setAuthentication(new AnonymousAuthenticationToken(
                "test", "anonymousUser", AuthorityUtils.createAuthorityList("ROLE_ANONYMOUS")));
    }

    private void login(String user, String authority) {
        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                user, null, AuthorityUtils.createAuthorityList(authority)));
    }
}
