package ovh.fahrenheit.commandkit.spring;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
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
import ovh.fahrenheit.commandkit.core.CommandBus;
import ovh.fahrenheit.commandkit.core.CommandHandler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class CommandProxyTest {

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void dispatchPreservesSecurityAndTransactions(boolean classProxy) {
        var manager = mock(PlatformTransactionManager.class);
        var success = new SimpleTransactionStatus();
        var failure = new SimpleTransactionStatus();

        when(manager.getTransaction(any())).thenReturn(success, failure);

        new ApplicationContextRunner()
                .withUserConfiguration(classProxy ? ClassProxies.class : InterfaceProxies.class)
                .withBean(PlatformTransactionManager.class, () -> manager)
                .withBean(MessageApplicationService.class)
                .run(context -> {
                    assertThat(context).hasNotFailed();

                    var service = context.getBean(Messages.class);
                    var bus = context.getBean(CommandBus.class);

                    assertThat(AopUtils.isCglibProxy(service)).isEqualTo(classProxy);
                    assertThat(AopUtils.isJdkDynamicProxy(service)).isEqualTo(!classProxy);

                    var previous = SecurityContextHolder.getContext();
                    try {
                        authenticate("READ");
                        assertThatThrownBy(() -> bus.dispatch(new Send("hello")))
                                .isInstanceOf(AccessDeniedException.class);
                        verifyNoInteractions(manager);

                        authenticate("WRITE");
                        assertThat(bus.dispatch(new Send("hello"))).isEqualTo("hello");
                        verify(manager).commit(success);

                        assertThatThrownBy(() -> bus.dispatch(new Cancel()))
                                .isInstanceOf(IllegalStateException.class)
                                .hasMessage("Cancellation rejected");
                        verify(manager).rollback(failure);
                    } finally {
                        SecurityContextHolder.setContext(previous);
                    }
                });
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

        @CommandHandler
        @PreAuthorize("hasAuthority('WRITE')")
        @Transactional
        R send(C command);

        @CommandHandler
        @Transactional
        void cancel(Cancel command);
    }

    static abstract class BaseService<C extends Command<R>, R> implements Messages<C, R> {

        @Override
        public R send(C command) {
            return result(command);
        }

        abstract R result(C command);

        @Override
        public void cancel(Cancel command) {
            throw new IllegalStateException("Cancellation rejected");
        }
    }

    static class MessageApplicationService extends BaseService<Send, String> {

        @Override
        String result(Send command) {
            return command.message();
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
