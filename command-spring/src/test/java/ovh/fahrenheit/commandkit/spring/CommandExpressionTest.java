package ovh.fahrenheit.commandkit.spring;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.NoUniqueBeanDefinitionException;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.security.access.PermissionEvaluator;
import org.springframework.security.access.hierarchicalroles.RoleHierarchy;
import org.springframework.security.access.hierarchicalroles.RoleHierarchyImpl;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.core.GrantedAuthorityDefaults;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import ovh.fahrenheit.commandkit.core.Command;
import ovh.fahrenheit.commandkit.core.CommandBus;
import ovh.fahrenheit.commandkit.core.CommandFingerprinter;
import ovh.fahrenheit.commandkit.core.CommandGateway;
import ovh.fahrenheit.commandkit.core.CommandHandler;
import ovh.fahrenheit.commandkit.core.CommandSubmission;
import ovh.fahrenheit.commandkit.core.IdempotencyKey;
import ovh.fahrenheit.commandkit.test.InMemoryCommandExecutionStore;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class CommandExpressionTest {

    private final ApplicationContextRunner context = new ApplicationContextRunner()
            .withUserConfiguration(Local.class, CommandGatewayConfiguration.class)
            .withBean(DocumentApplicationService.class);

    @AfterEach
    void clearAuthentication() {
        SecurityContextHolder.clearContext();
    }

    @ParameterizedTest
    @ValueSource(strings = {"APP_", ""})
    void rechecksInheritedRolesAndPermissionsBeforeEveryLookup(String prefix) {
        // Arrange
        var store = spy(new InMemoryCommandExecutionStore());
        var permissions = mock(PermissionEvaluator.class);
        var hierarchy = RoleHierarchyImpl.fromHierarchy(prefix + "ADMIN > " + prefix + "READER");
        var configured = context.withBean(InMemoryCommandExecutionStore.class, () -> store)
                .withBean(RoleHierarchy.class, () -> hierarchy)
                .withBean(PermissionEvaluator.class, () -> permissions)
                .withBean(GrantedAuthorityDefaults.class, () -> new GrantedAuthorityDefaults(prefix));

        configured.run(application -> {
            var bus = application.getBean(CommandBus.class);
            var gateway = application.getBean(CommandGateway.class);
            var command = new Read("report");
            var request = new CommandSubmission<>(command, "read", new IdempotencyKey(UUID.randomUUID()),
                    CommandFingerprinter.SHA256.fingerprint(command.id()));
            var admin = login(prefix + "ADMIN");
            when(permissions.hasPermission(admin, command, "read")).thenReturn(true);

            // Act
            var direct = bus.dispatch(command);
            var first = gateway.execute(request);
            var replay = gateway.execute(request);

            // Assert
            assertThat(direct).isEqualTo("report");
            assertThat(replay).isEqualTo(first.asReplay());

            // Arrange
            when(permissions.hasPermission(admin, command, "read")).thenReturn(false);

            // Act & Assert
            assertThatThrownBy(() -> bus.dispatch(command)).isInstanceOf(CommandAccessDeniedException.class);
            assertThatThrownBy(() -> gateway.execute(request)).isInstanceOf(CommandAccessDeniedException.class);

            // Arrange
            var other = login("ROLE_READER");
            when(permissions.hasPermission(other, command, "read")).thenReturn(true);

            // Act & Assert
            assertThatThrownBy(() -> bus.dispatch(command)).isInstanceOf(CommandAccessDeniedException.class);
            assertThatThrownBy(() -> gateway.execute(request)).isInstanceOf(CommandAccessDeniedException.class);

            // Assert
            verify(store, times(2)).executeScoped(any(), any(), any(), any());
        });
    }

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void missingPermissionEvaluatorDeniesBeforeStorageWithoutLoggingTargets(CapturedOutput output) {
        // Arrange
        var store = spy(new InMemoryCommandExecutionStore());
        context.withBean(InMemoryCommandExecutionStore.class, () -> store).run(application -> {
            var bus = application.getBean(CommandBus.class);
            var gateway = application.getBean(CommandGateway.class);
            var command = new Read("private-document");
            var request = new CommandSubmission<>(command, "read", new IdempotencyKey(UUID.randomUUID()),
                    CommandFingerprinter.SHA256.fingerprint(command.id()));
            login("ROLE_READER");

            // Act & Assert
            assertThatThrownBy(() -> bus.dispatch(command)).isInstanceOf(CommandAccessDeniedException.class);
            assertThatThrownBy(() -> gateway.execute(request)).isInstanceOf(CommandAccessDeniedException.class);
            assertThatThrownBy(() -> bus.dispatch(new Lookup("private-identifier")))
                    .isInstanceOf(CommandAccessDeniedException.class);

            // Assert
            verifyNoInteractions(store);
            assertThat(output.getAll()).doesNotContain("private-document", "private-identifier");
        });
    }

    @Test
    void usesTheHostEvaluatorForIdentifierBasedPermissions() {
        // Arrange
        var permissions = mock(PermissionEvaluator.class);
        context.withBean(PermissionEvaluator.class, () -> permissions).run(application -> {
            var bus = application.getBean(CommandBus.class);
            var reader = login("ROLE_READER");
            when(permissions.hasPermission(reader, "report", "Document", "read")).thenReturn(true);

            // Act & Assert
            assertThat(bus.dispatch(new Lookup("report"))).isEqualTo("report");
            assertThatThrownBy(() -> bus.dispatch(new Lookup("other"))).isInstanceOf(CommandAccessDeniedException.class);
        });
    }

    @Test
    void ambiguousEvaluatorsFailAtStartup() {
        // Arrange
        var configured = context.withBean("first", PermissionEvaluator.class, () -> mock(PermissionEvaluator.class))
                .withBean("second", PermissionEvaluator.class, () -> mock(PermissionEvaluator.class));

        // Act
        configured.run(application -> {
            // Assert
            assertThat(application).hasFailed();
            assertThat(application.getStartupFailure()).isInstanceOf(NoUniqueBeanDefinitionException.class);
        });
    }

    @EnableCommandKit
    static class Local {
    }

    record Read(String id) implements Command<String> {
    }

    record Lookup(String id) implements Command<String> {
    }

    static class DocumentApplicationService {

        @CommandHandler
        @CommandAuthorize("hasRole('READER') and hasPermission(#command, 'read')")
        public String read(Read command) {
            return command.id();
        }

        @CommandHandler
        @CommandAuthorize("hasPermission(#command.id, 'Document', 'read')")
        public String lookup(Lookup command) {
            return command.id();
        }
    }

    ////////////////////
    // HELPER METHODS
    ////////////////////

    private UsernamePasswordAuthenticationToken login(String authority) {
        var authentication = UsernamePasswordAuthenticationToken.authenticated(
                "reader", null, AuthorityUtils.createAuthorityList(authority));
        SecurityContextHolder.getContext().setAuthentication(authentication);

        return authentication;
    }
}
