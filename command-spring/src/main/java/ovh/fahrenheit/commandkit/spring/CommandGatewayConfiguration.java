package ovh.fahrenheit.commandkit.spring;

import jakarta.validation.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;
import ovh.fahrenheit.commandkit.core.CommandAuditExtractor;
import ovh.fahrenheit.commandkit.core.CommandAuthorizer;
import ovh.fahrenheit.commandkit.core.CommandBus;
import ovh.fahrenheit.commandkit.core.CommandExecutionStore;
import ovh.fahrenheit.commandkit.core.CommandFailureClassifier;
import ovh.fahrenheit.commandkit.core.CommandGateway;
import ovh.fahrenheit.commandkit.core.CommandMetadataProvider;
import ovh.fahrenheit.commandkit.core.CommandObservation.Failure;
import ovh.fahrenheit.commandkit.core.CommandObserver;
import ovh.fahrenheit.commandkit.core.IdempotencyPolicy;
import ovh.fahrenheit.commandkit.core.IdempotencyScopeResolver;
import ovh.fahrenheit.commandkit.spring.internal.GatewayPolicySettings;

import java.util.Objects;

/** Shared gateway defaults for explicit MVC configuration and the Boot starter. */
public final class CommandGatewayConfiguration {

    private static final Logger log = LoggerFactory.getLogger(CommandGatewayConfiguration.class);

    @Bean
    CommandGateway commandGateway(CommandBus commands, ObjectProvider<CommandExecutionStore> stores,
                                  ObjectProvider<IdempotencyScopeResolver> resolvers,
                                  ObjectProvider<CommandMetadataProvider> metadata,
                                  ObjectProvider<CommandAuthorizer> authorizers,
                                  ObjectProvider<CommandHandlerScanner> scanners,
                                  ObjectProvider<CommandAuditExtractor> extractors,
                                  ObjectProvider<CommandObserver> observers,
                                  ObjectProvider<CommandFailureClassifier> classifiers,
                                  ObjectProvider<GatewayPolicySettings> settings,
                                  ConfigurableListableBeanFactory beans, Environment environment) {
        var policy = settings.getIfAvailable(() -> GatewayPolicySettings.from(environment)).policy();
        var resolver = resolvers.getIfAvailable();
        var host = authorizers.getIfAvailable(() -> CommandAuthorizer.PERMIT_ALL);
        var scanner = scanners.getIfAvailable();
        CommandAuthorizer access = command -> {
            host.authorize(command);
            if (scanner != null) {
                scanner.authorize(command);
            }
        };

        var classifier = classifiers.getIfAvailable(() -> CommandFailureClassifier.DEFAULT);
        var builder = CommandGateway.builder(commands)
                .authorizer(access)
                .failureClassifier((cause, fallback) -> classify(classifier, cause, fallback));

        stores.ifAvailable(builder::executionStore);
        metadata.ifAvailable(builder::metadataProvider);
        extractors.ifAvailable(builder::auditExtractor);
        observers.orderedStream().forEachOrdered(builder::observer);

        if (resolver != null) {
            builder.scopeResolver(resolver);
        }

        if (policy != null) {
            builder.idempotencyPolicy(policy);
        }

        var gateway = builder.build();

        if (gateway.idempotencyPolicy() != IdempotencyPolicy.DISABLED && resolver == null
                && CommandHandlerScanner.securityAvailable(beans.getBeanClassLoader())) {
            log.warn("Global idempotency with Spring Security on the classpath may share results across users. "
                    + "Consider an IdempotencyScopeResolver.");
        }

        return gateway;
    }

    ////////////////////
    // HELPER METHODS
    ////////////////////

    private static Failure classify(CommandFailureClassifier classifier, RuntimeException cause, Failure fallback) {
        if (!(cause instanceof ConstraintViolationException) || fallback == Failure.BUSINESS) {
            return classifier.classify(cause, fallback);
        }

        // Preserve the Jakarta default even when the host classifier fails. Core does not know Jakarta.
        try {
            return Objects.requireNonNullElse(classifier.classify(cause, Failure.VALIDATION), Failure.VALIDATION);
        } catch (RuntimeException ignored) {
            return Failure.VALIDATION;
        }
    }
}
