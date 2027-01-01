package ovh.fahrenheit.writ.spring;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.aop.framework.AopProxyUtils;
import org.springframework.aop.support.AopUtils;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.BeanCreationException;
import org.springframework.beans.factory.BeanFactory;
import org.springframework.beans.factory.BeanFactoryAware;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.core.ResolvableType;
import org.springframework.core.env.Environment;
import org.springframework.util.ClassUtils;
import org.springframework.util.ReflectionUtils;
import ovh.fahrenheit.writ.core.Command;
import ovh.fahrenheit.writ.core.CommandAuthorizer;
import ovh.fahrenheit.writ.core.CommandBus;
import ovh.fahrenheit.writ.core.CommandChain;
import ovh.fahrenheit.writ.core.CommandContext;
import ovh.fahrenheit.writ.core.CommandHandlerNotFoundException;
import ovh.fahrenheit.writ.core.CommandInterceptor;
import ovh.fahrenheit.writ.core.CommandMetadataProvider;
import ovh.fahrenheit.writ.core.CommandPipeline;
import ovh.fahrenheit.writ.core.CommandValidator;
import ovh.fahrenheit.writ.core.ContextualCommandBus;
import ovh.fahrenheit.writ.core.internal.CommandDispatcher;
import ovh.fahrenheit.writ.spring.internal.CommandMethods;
import ovh.fahrenheit.writ.spring.internal.CommandSecuritySettings;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Discovers annotated command handlers on eager singleton Spring beans at startup.
 *
 * <p>Validates handler signatures and freezes the registry after singleton
 * initialization, rejecting duplicate command registrations. Invocation uses the
 * final Spring proxies so that configured advice remains effective.
 *
 */
public class CommandHandlerScanner extends ContextualCommandBus implements BeanPostProcessor,
        BeanFactoryAware, SmartInitializingSingleton {

    private static final Logger log = LoggerFactory.getLogger(CommandHandlerScanner.class);

    private final List<HandlerMethod> discoveredHandlers = new ArrayList<>();

    private final Set<Class<?>> unmatchedCommands = new HashSet<>();

    private ConfigurableListableBeanFactory beanFactory;

    private volatile CommandBus dispatcher;

    private volatile CommandAuthorizer authorizer;

    private volatile CommandMetadataProvider metadataProvider;

    @Override
    public void setBeanFactory(BeanFactory beanFactory) throws BeansException {
        if (!(beanFactory instanceof ConfigurableListableBeanFactory configurable)) {
            throw new IllegalStateException("Command handler discovery requires a configurable bean factory");
        }

        this.beanFactory = configurable;
    }

    @Override
    public Object postProcessAfterInitialization(Object bean, String beanName) throws BeansException {
        var targetClass = AopProxyUtils.ultimateTargetClass(bean);
        var methods = CommandMethods.declaredHandlers(targetClass, beanName);

        if (methods.isEmpty()) {
            return bean;
        }

        if (dispatcher != null || !beanFactory.isSingleton(beanName)) {
            throw new BeanCreationException(beanName,
                    "Command handlers must be eager singleton beans registered before startup completes");
        }

        for (var method : methods) {
            var commandClass = validate(beanName, method);
            discoveredHandlers.add(new HandlerMethod(beanName, method, commandClass));
        }

        return bean;
    }

    /** Registers exposed command types for startup diagnostics before singleton initialization finishes. */
    public void checkExposedCommands(Collection<Class<? extends Command<?>>> commandClasses) {
        unmatchedCommands.addAll(commandClasses);
    }

    @Override
    public void afterSingletonsInstantiated() {
        rejectUndiscoveredLazyHandlers();

        var builder = CommandDispatcher.builder();
        var rules = new HashMap<Class<?>, CommandAuthorizer>();
        var fallback = unannotatedHandlerPolicy();
        SpringCommandSecurity security = null;

        // Resolve the final beans here so invocation always goes through their Spring proxies.
        for (var handler : discoveredHandlers) {
            var bean = beanFactory.getBean(handler.beanName());

            if (AopUtils.isCglibProxy(bean) && Modifier.isFinal(handler.method().getModifiers())) {
                throw new BeanCreationException(handler.beanName(),
                        "A class proxy cannot advise final @CommandHandler method " + handler.method());
            }

            var method = invocableMethod(handler.method(), bean);

            ReflectionUtils.makeAccessible(method);
            register(builder, handler.commandClass(), bean, method);
            unmatchedCommands.remove(handler.commandClass());

            var annotation = handler.method().getDeclaredAnnotation(CommandAuthorize.class);
            if (annotation == null) {
                rules.put(handler.commandClass(), fallback);
                continue;
            }

            if (security == null) {
                if (!securityAvailable(beanFactory.getBeanClassLoader())) {
                    throw new BeanCreationException(handler.beanName(), "@CommandAuthorize requires spring-security-core");
                }

                security = new SpringCommandSecurity(beanFactory);
            }

            rules.put(handler.commandClass(), security.compile(annotation.value()));
        }

        for (var commandClass : unmatchedCommands) {
            log.warn("No handler found for command {}", commandClass.getName());
        }

        unmatchedCommands.clear();

        var interceptors = new ArrayList<>(beanFactory.getBeanProvider(CommandInterceptor.class)
                .orderedStream().toList());
        var instrumentation = beanFactory.getBeanProvider(ValidationInstrumentation.class).getIfAvailable();
        var beanValidator = beanFactory.getBeanProvider(jakarta.validation.Validator.class).getIfAvailable();

        if (beanValidator != null) {
            // The innermost interceptor checks constraints before any custom validator.
            interceptors.add(new BeanValidationInterceptor(beanValidator, instrumentation));
        }

        List<CommandValidator<?>> validators = new ArrayList<>();
        beanFactory.getBeanProvider(CommandValidator.class).orderedStream()
                .forEach(validator -> validators.add(instrument(bindValidator((CommandValidator<?>) validator),
                        instrumentation)));

        metadataProvider = beanFactory.getBeanProvider(CommandMetadataProvider.class).getIfAvailable();
        authorizer = accessPolicy(Map.copyOf(rules));
        dispatcher = new CommandPipeline(builder.build(), interceptors, validators);

        log.info("Command handler registry initialized with {} handlers", discoveredHandlers.size());
        discoveredHandlers.clear();
    }

    /**
     * Check the host authorizer and then the handler rule. The default gateway calls this
     * before replay lookup. Forwarding the same attempt to this scanner reuses both checks.
     */
    public void authorize(Command<?> command) {
        if (dispatcher == null) {
            throw new IllegalStateException("Command handlers are not initialized yet");
        }

        CommandContext.authorizeOnce(authorizer, command);
    }

    static boolean securityAvailable(ClassLoader loader) {
        return ClassUtils.isPresent("org.springframework.security.core.context.SecurityContextHolder", loader);
    }

    @Override
    protected CommandMetadataProvider metadataProvider() {
        return metadataProvider;
    }

    @Override
    protected <R> R dispatchInContext(Command<R> command) {
        authorize(command);

        return forward(dispatcher, command);
    }

    ////////////////////
    // HELPER METHODS
    ////////////////////

    private CommandAuthorizer unannotatedHandlerPolicy() {
        if (!CommandSecuritySettings.requiresAuthentication(beanFactory.getBean(Environment.class))) {
            return CommandAuthorizer.PERMIT_ALL;
        }

        if (!securityAvailable(beanFactory.getBeanClassLoader())) {
            throw new BeanCreationException(CommandSecuritySettings.REQUIRE_AUTHENTICATION
                    + " requires spring-security-core");
        }

        return SpringCommandSecurity.authenticated();
    }

    private void rejectUndiscoveredLazyHandlers() {
        for (var name : beanFactory.getBeanDefinitionNames()) {
            var definition = beanFactory.getMergedBeanDefinition(name);
            if (!definition.isLazyInit() || definition.isAbstract() || beanFactory.containsSingleton(name)) {
                continue;
            }

            // Inspect the predicted type without creating a lazy bean or initializing a FactoryBean.
            var type = beanFactory.getType(name, false);
            if (type != null && !CommandMethods.declaredHandlers(ClassUtils.getUserClass(type), name).isEmpty()) {
                throw new BeanCreationException(name, "@CommandHandler on " + type.getName()
                        + " requires an eager singleton. Remove @Lazy or use @Lazy(false) on the service "
                        + "when spring.main.lazy-initialization=true.");
            }
        }
    }

    private <C extends Command<?>> CommandValidator<C> instrument(CommandValidator<C> validator,
                                                                  ValidationInstrumentation instrumentation) {
        if (instrumentation == null) {
            return validator;
        }

        return CommandValidator.forType(validator.commandType(),
                command -> instrumentation.observeValidation(() -> validator.validate(command)));
    }

    private CommandAuthorizer accessPolicy(Map<Class<?>, CommandAuthorizer> rules) {
        var host = beanFactory.getBeanProvider(CommandAuthorizer.class)
                .getIfAvailable(() -> CommandAuthorizer.PERMIT_ALL);

        return command -> {
            host.authorize(command);

            var rule = rules.get(command.getClass());

            if (rule == null) {
                // A removed handler must not silently turn its old private results public.
                throw new CommandHandlerNotFoundException(command.getClass());
            }

            rule.authorize(command);
        };
    }

    private Method invocableMethod(Method method, Object bean) {
        if (AopUtils.isJdkDynamicProxy(bean)) {
            var targetClass = AopProxyUtils.ultimateTargetClass(bean);

            // A specialized implementation may only expose the erased signature on the interface.
            for (var candidate : bean.getClass().getMethods()) {
                if (candidate.getName().equals(method.getName())
                        && AopUtils.getMostSpecificMethod(candidate, targetClass).equals(method)) {
                    return candidate;
                }
            }
        }

        return AopUtils.selectInvocableMethod(method, bean.getClass());
    }

    @SuppressWarnings("unchecked")
    private <C extends Command<?>> CommandValidator<C> bindValidator(CommandValidator<C> validator) {
        if (validator.commandType() != null) {
            return validator;
        }

        var target = AopProxyUtils.ultimateTargetClass(validator);
        var type = ResolvableType.forClass(target).as(CommandValidator.class).resolveGeneric(0);

        if (type == null || !Command.class.isAssignableFrom(type) || type.isInterface()
                || Modifier.isAbstract(type.getModifiers())) {
            throw new BeanCreationException("Cannot infer command type for " + target.getName()
                    + ". Bind the validator with CommandValidator.forType");
        }

        return CommandValidator.forType((Class<C>) type, validator);
    }

    private Class<?> validate(String beanName, Method method) {
        var commandClass = method.getParameterCount() == 1
                ? method.getParameterTypes()[0]
                : null;

        if (commandClass == null || !Command.class.isAssignableFrom(commandClass)) {
            throw new BeanCreationException(beanName,
                    "Invalid @CommandHandler method " + method.toGenericString()
                            + ": expected exactly one parameter implementing " + Command.class.getName());
        }

        var resultType = ResolvableType.forClass(commandClass).as(Command.class).getGeneric();
        var returnType = ResolvableType.forMethodReturnType(method);
        boolean matchingReturnType = (resultType.resolve() == returnType.resolve()
                && resultType.isAssignableFrom(returnType) && returnType.isAssignableFrom(resultType))
                || (resultType.resolve() == Void.class && method.getReturnType() == void.class);
        if (!Modifier.isPublic(method.getModifiers())
                || Modifier.isStatic(method.getModifiers())
                || Modifier.isAbstract(method.getModifiers())
                || resultType.resolve() == null
                || !matchingReturnType
                || commandClass.isInterface()
                || Modifier.isAbstract(commandClass.getModifiers())) {
            throw new BeanCreationException(beanName,
                    "Invalid @CommandHandler method " + method.toGenericString()
                            + ": expected a public instance method returning " + resultType + " "
                            + "with exactly one parameter of type "
                            + commandClass.getName());
        }

        return commandClass;
    }

    @SuppressWarnings("unchecked")
    private <R> void register(CommandDispatcher.Builder builder, Class<?> commandClass,
                              Object bean, Method method) {
        // Handler discovery has already checked the concrete command/result pair.
        builder.register((Class<? extends Command<R>>) commandClass, command -> (R) invoke(bean, method, command));
    }

    private Object invoke(Object bean, Method method, Command<?> command) {
        try {
            return method.invoke(bean, command);
        } catch (InvocationTargetException exception) {
            var cause = exception.getCause();

            if (cause instanceof RuntimeException runtime) {
                throw runtime;
            }

            if (cause instanceof Error error) {
                throw error;
            }

            throw new IllegalStateException(
                    "Command handler threw a checked exception: " + method.toGenericString(), cause);
        } catch (IllegalAccessException exception) {
            throw new IllegalStateException(
                    "Command handler is not accessible: " + method.toGenericString(), exception);
        }
    }

    private record BeanValidationInterceptor(jakarta.validation.Validator validator,
                                             ValidationInstrumentation instrumentation) implements CommandInterceptor {

        @Override
        public <R> R intercept(Command<R> command, CommandChain<R> chain) {
            if (instrumentation == null) {
                validate(command);
            } else {
                instrumentation.observeValidation(() -> validate(command));
            }

            return chain.proceed();
        }

        ////////////////////
        // HELPER METHODS
        ////////////////////

        private void validate(Command<?> command) {
            var violations = validator.validate(command);
            if (!violations.isEmpty()) {
                throw new jakarta.validation.ConstraintViolationException(violations);
            }
        }
    }

    private record HandlerMethod(String beanName, Method method, Class<?> commandClass) {
    }
}
