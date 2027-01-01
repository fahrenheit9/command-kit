package ovh.fahrenheit.commandkit.spring;

import org.aopalliance.intercept.MethodInterceptor;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.aop.ProxyMethodInvocation;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.aop.support.AopUtils;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.SimpleTransactionStatus;
import ovh.fahrenheit.commandkit.core.Command;
import ovh.fahrenheit.commandkit.core.CommandAuthorizer;
import ovh.fahrenheit.commandkit.core.CommandBus;
import ovh.fahrenheit.commandkit.core.CommandContext;
import ovh.fahrenheit.commandkit.core.CommandExecution;
import ovh.fahrenheit.commandkit.core.CommandFingerprinter;
import ovh.fahrenheit.commandkit.core.CommandGateway;
import ovh.fahrenheit.commandkit.core.CommandHandler;
import ovh.fahrenheit.commandkit.core.CommandReceipt;
import ovh.fahrenheit.commandkit.core.CommandSubmission;
import ovh.fahrenheit.commandkit.core.ContextualCommandBus;
import ovh.fahrenheit.commandkit.core.IdempotencyKey;
import ovh.fahrenheit.commandkit.core.IdempotencyScope;
import ovh.fahrenheit.commandkit.core.ScopedCommandExecutionStore;

import java.time.Clock;
import java.util.ArrayList;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class CommandProxyTest {

    private static final String INSPECT_NAME = "inspect";

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void dispatchPreservesSecurityAndTransactions(boolean classProxy) {
        // Arrange
        var manager = mock(PlatformTransactionManager.class);
        var success = new SimpleTransactionStatus();
        var failure = new SimpleTransactionStatus();

        when(manager.getTransaction(any())).thenReturn(success, failure);

        // Act
        new ApplicationContextRunner()
                .withUserConfiguration(classProxy ? ClassProxies.class : InterfaceProxies.class)
                .withBean(PlatformTransactionManager.class, () -> manager)
                .withBean(MessageApplicationService.class)
                .run(context -> {
                    // Assert
                    assertThat(context).hasNotFailed();

                    var service = context.getBean(Messages.class);
                    var bus = context.getBean(CommandBus.class);

                    assertThat(AopUtils.isCglibProxy(service)).isEqualTo(classProxy);
                    assertThat(AopUtils.isJdkDynamicProxy(service)).isEqualTo(!classProxy);

                    // Arrange
                    var previous = SecurityContextHolder.getContext();
                    try {
                        authenticate("READ");

                        // Act & Assert
                        assertThatThrownBy(() -> bus.dispatch(new Send("hello")))
                                .isInstanceOf(AccessDeniedException.class);

                        // Assert
                        verifyNoInteractions(manager);

                        // Act & Assert
                        assertThatThrownBy(() -> bus.dispatch(new Cancel()))
                                .isInstanceOf(CommandAccessDeniedException.class);

                        // Assert
                        verifyNoInteractions(manager);

                        // Arrange
                        authenticate("WRITE");

                        // Act & Assert
                        assertThat(bus.dispatch(new Send("hello"))).isEqualTo("hello");

                        // Assert
                        verify(manager).commit(success);

                        // Act & Assert
                        assertThatThrownBy(() -> bus.dispatch(new Cancel()))
                                .isInstanceOf(IllegalStateException.class)
                                .hasMessage("Cancellation rejected");

                        // Assert
                        verify(manager).rollback(failure);
                    } finally {
                        SecurityContextHolder.setContext(previous);
                    }
                });
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void gatewayPreservesDispatchAdviceAndAttemptThroughBusProxy(boolean classProxy) {
        // Arrange
        var calls = new AtomicInteger();
        var factory = new ProxyFactory(new InspectingBus());
        factory.setInterfaces(CommandBus.class);
        factory.setProxyTargetClass(classProxy);
        factory.addAdvice((MethodInterceptor) invocation -> {
            if (invocation.getMethod().getName().equals("dispatch")) {
                calls.incrementAndGet();
            }

            return invocation.proceed();
        });
        var gateway = new CommandGateway((CommandBus) factory.getProxy());

        // Act
        var execution = gateway.execute(new CommandSubmission<>(new Inspect(), INSPECT_NAME));

        // Assert
        assertThat(calls).hasValue(1);
        assertThat(execution.result().commandId()).isEqualTo(execution.receipt().commandId());
        assertThat(execution.result().causationId()).isNull();
        assertThat(CommandContext.current()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void proxyRetryRestoresTheGatewayAttemptAfterSameInstanceChildFailure(boolean classProxy) {
        // Arrange
        var attempts = new ArrayList<CommandContext>();
        var child = CommandBus.builder().register(Inspect.class, command -> {
            attempts.add(CommandContext.current().orElseThrow());

            throw new IllegalStateException("Transient failure");
        }).build();
        var delegate = CommandBus.builder().register(Inspect.class, command -> {
            var context = CommandContext.current().orElseThrow();
            attempts.add(context);
            if (attempts.size() == 1) {
                return child.dispatch(command);
            }

            return context;
        }).build();
        var factory = new ProxyFactory(new InspectingBus(delegate));
        factory.setInterfaces(CommandBus.class);
        factory.setProxyTargetClass(classProxy);
        factory.addAdvice((MethodInterceptor) invocation -> {
            var method = (ProxyMethodInvocation) invocation;
            try {
                return method.invocableClone().proceed();
            } catch (IllegalStateException failure) {
                return method.invocableClone().proceed();
            }
        });
        var gateway = new CommandGateway((CommandBus) factory.getProxy());

        // Act
        var execution = gateway.execute(new CommandSubmission<>(new Inspect(), INSPECT_NAME));

        // Assert
        assertThat(attempts).hasSize(3);
        var parent = attempts.getFirst();
        var failedChild = attempts.get(1);
        assertThat(failedChild.commandId()).isNotEqualTo(parent.commandId());
        assertThat(failedChild.causationId()).isEqualTo(parent.commandId());
        assertThat(failedChild.metadata()).isSameAs(parent.metadata());
        assertThat(attempts.getLast()).isSameAs(parent);
        assertThat(execution.result()).isSameAs(parent);
        assertThat(execution.result().commandId()).isEqualTo(execution.receipt().commandId());
        assertThat(execution.result().causationId()).isNull();
        assertThat(CommandContext.current()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void globalScopeEntersTransactionalStoreMethodThroughProxy(boolean classProxy) {
        // Arrange
        var manager = mock(PlatformTransactionManager.class);
        var status = new SimpleTransactionStatus();
        when(manager.getTransaction(any())).thenReturn(status);

        new ApplicationContextRunner()
                .withUserConfiguration(classProxy ? ClassTransactions.class : InterfaceTransactions.class)
                .withBean(PlatformTransactionManager.class, () -> manager)
                .withBean(TransactionalStore.class)
                .run(context -> {
                    var store = context.getBean(ScopedCommandExecutionStore.class);
                    var gateway = CommandGateway.builder(new InspectingBus())
                            .authorizer(CommandAuthorizer.PERMIT_ALL)
                            .executionStore(store)
                            .clock(Clock.systemUTC())
                            .build();
                    var key = new IdempotencyKey(UUID.randomUUID());

                    // Act
                    var execution = gateway.execute(new CommandSubmission<>(new Inspect(), INSPECT_NAME, key,
                            CommandFingerprinter.SHA256.fingerprint("{}")));

                    // Assert
                    assertThat(execution.result().commandId()).isEqualTo(execution.receipt().commandId());
                    verify(manager).commit(status);
                });
    }

    record Inspect() implements Command<CommandContext> {
    }

    static class InspectingBus extends ContextualCommandBus {

        private final CommandBus delegate;

        InspectingBus() {
            this(CommandBus.builder().register(Inspect.class, command -> CommandContext.current().orElseThrow()).build());
        }

        InspectingBus(CommandBus delegate) {
            this.delegate = delegate;
        }

        @Override
        protected <R> R dispatchInContext(Command<R> command) {
            return forward(delegate, command);
        }
    }

    @Configuration(proxyBeanMethods = false)
    @EnableTransactionManagement
    static class InterfaceTransactions {
    }

    @Configuration(proxyBeanMethods = false)
    @EnableTransactionManagement(proxyTargetClass = true)
    static class ClassTransactions {
    }

    static class TransactionalStore implements ScopedCommandExecutionStore {

        @Override
        @Transactional
        public <R> CommandExecution<R> executeScoped(IdempotencyScope scope, CommandSubmission<R> submission,
                                                     CommandReceipt candidate, Supplier<R> handler) {
            assertThat(scope).isEqualTo(IdempotencyScope.GLOBAL);

            return new CommandExecution<>(candidate, handler.get());
        }
    }

    @Configuration(proxyBeanMethods = false)
    @EnableCommandKit
    @EnableMethodSecurity
    @EnableTransactionManagement
    static class InterfaceProxies {
    }

    @Configuration(proxyBeanMethods = false)
    @EnableCommandKit
    @EnableMethodSecurity
    @EnableTransactionManagement(proxyTargetClass = true)
    static class ClassProxies {
    }

    record Send(String message) implements Command<String> {
    }

    record Cancel() implements Command<Void> {
    }

    interface Messages<C extends Command<R>, R> {

        R send(C command);

        void cancel(Cancel command);
    }

    static class MessageApplicationService implements Messages<Send, String> {

        @Override
        @CommandHandler
        @PreAuthorize("hasAuthority('WRITE')")
        @Transactional
        public String send(Send command) {
            return command.message();
        }

        @Override
        @CommandHandler
        @CommandAuthorize("hasAuthority('WRITE')")
        @Transactional
        public void cancel(Cancel command) {
            throw new IllegalStateException("Cancellation rejected");
        }
    }

    ////////////////////
    // HELPER METHODS
    ////////////////////

    private void authenticate(String authority) {
        var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                "test", null, AuthorityUtils.createAuthorityList(authority)));
        SecurityContextHolder.setContext(context);
    }
}
