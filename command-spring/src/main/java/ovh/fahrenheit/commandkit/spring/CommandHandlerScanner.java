package ovh.fahrenheit.commandkit.spring;

import lombok.extern.slf4j.Slf4j;
import org.springframework.aop.framework.AopProxyUtils;
import org.springframework.aop.support.AopUtils;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.BeanCreationException;
import org.springframework.beans.factory.BeanFactory;
import org.springframework.beans.factory.BeanFactoryAware;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.core.MethodIntrospector;
import org.springframework.core.ResolvableType;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.util.ReflectionUtils;
import ovh.fahrenheit.commandkit.core.Command;
import ovh.fahrenheit.commandkit.core.CommandBus;
import ovh.fahrenheit.commandkit.core.CommandChain;
import ovh.fahrenheit.commandkit.core.CommandHandler;
import ovh.fahrenheit.commandkit.core.CommandInterceptor;
import ovh.fahrenheit.commandkit.core.CommandPipeline;
import ovh.fahrenheit.commandkit.core.CommandValidator;
import ovh.fahrenheit.commandkit.core.internal.CommandDispatcher;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;

/**
 * Discovers annotated command handlers on eager singleton Spring beans at startup.
 *
 * <p>Validates handler signatures and freezes the registry after singleton
 * initialization, rejecting duplicate command registrations. Invocation uses the
 * final Spring proxies so that configured advice remains effective.
 *
 */
@Slf4j
public class CommandHandlerScanner implements BeanPostProcessor, BeanFactoryAware,
        SmartInitializingSingleton, CommandBus {

    private final List<HandlerMethod> discoveredHandlers = new ArrayList<>();

    private ConfigurableListableBeanFactory beanFactory;

    private volatile CommandBus dispatcher;

    @Override
    public void setBeanFactory(BeanFactory beanFactory) throws BeansException {
        if (!(beanFactory instanceof ConfigurableListableBeanFactory configurable)) {
            throw new IllegalStateException("Command handler discovery requires a configurable bean factory");
        }

        this.beanFactory = configurable;
    }

    @Override
    public Object postProcessAfterInitialization(Object bean, String beanName) throws BeansException {
        var methods = MethodIntrospector.selectMethods(
                AopProxyUtils.ultimateTargetClass(bean),
                (ReflectionUtils.MethodFilter) method ->
                        AnnotatedElementUtils.hasAnnotation(method, CommandHandler.class)
        );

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

    @Override
    public void afterSingletonsInstantiated() {
        var builder = CommandDispatcher.builder();

        // Resolve the final beans here so invocation always goes through their Spring proxies.
        for (var handler : discoveredHandlers) {
            var bean = beanFactory.getBean(handler.beanName());

            var method = AopUtils.selectInvocableMethod(handler.method(), bean.getClass());

            ReflectionUtils.makeAccessible(method);
            register(builder, handler.commandClass(), bean, method);
        }

        var interceptors = new ArrayList<>(beanFactory.getBeanProvider(CommandInterceptor.class)
                .orderedStream().toList());
        var beanValidator = beanFactory.getBeanProvider(jakarta.validation.Validator.class).getIfAvailable();

        if (beanValidator != null) {
            // The innermost interceptor checks constraints before any custom validator.
            interceptors.add(new BeanValidationInterceptor(beanValidator));
        }

        List<CommandValidator<?>> validators = new ArrayList<>();
        beanFactory.getBeanProvider(CommandValidator.class).orderedStream()
                .forEach(validator -> validators.add(bindValidator((CommandValidator<?>) validator)));

        dispatcher = new CommandPipeline(builder.build(), interceptors, validators);
        log.info("Command handler registry initialized with {} handlers", discoveredHandlers.size());
        discoveredHandlers.clear();
    }

    @Override
    public <R> R dispatch(Command<R> command) {
        var ready = dispatcher;

        if (ready == null) {
            throw new IllegalStateException("Command handlers are not initialized yet");
        }

        return ready.dispatch(command);
    }

    ////////////////////
    // HELPER METHODS
    ////////////////////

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
        if (method.getParameterCount() != 1 || !Command.class.isAssignableFrom(method.getParameterTypes()[0])) {
            throw new BeanCreationException(beanName,
                    "Invalid @CommandHandler method " + method.toGenericString()
                            + ": expected exactly one parameter implementing " + Command.class.getName());
        }

        var commandClass = method.getParameterTypes()[0];
        var resultType = ResolvableType.forClass(commandClass).as(Command.class).getGeneric();
        boolean matchingReturnType = resultType.equalsType(ResolvableType.forMethodReturnType(method))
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

    private record BeanValidationInterceptor(jakarta.validation.Validator validator) implements CommandInterceptor {

        @Override
        public <R> R intercept(Command<R> command, CommandChain<R> chain) {
            var violations = validator.validate(command);
            if (!violations.isEmpty()) {
                throw new jakarta.validation.ConstraintViolationException(violations);
            }

            return chain.proceed();
        }
    }

    private record HandlerMethod(String beanName, Method method, Class<?> commandClass) {
    }
}
