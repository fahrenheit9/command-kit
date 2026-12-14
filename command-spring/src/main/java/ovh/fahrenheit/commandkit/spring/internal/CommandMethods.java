package ovh.fahrenheit.commandkit.spring.internal;

import org.springframework.beans.factory.BeanCreationException;
import org.springframework.util.ClassUtils;
import org.springframework.util.ReflectionUtils;
import ovh.fahrenheit.commandkit.core.CommandHandler;
import ovh.fahrenheit.commandkit.spring.CommandAuthorize;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;

/** Inspects original declarations before Spring can merge or hide overridden methods. */
public final class CommandMethods {

    public static List<Method> declaredHandlers(Class<?> target, String beanName) {
        var handlers = new ArrayList<Method>();
        ReflectionUtils.MethodCallback inspect = method -> {
            boolean handler = method.isAnnotationPresent(CommandHandler.class);
            boolean secured = method.isAnnotationPresent(CommandAuthorize.class);

            if (!handler && !secured) {
                return;
            }

            if (method.getDeclaringClass() != target || target.isInterface()
                    || Modifier.isAbstract(method.getModifiers())) {
                throw new BeanCreationException(beanName, "Declare @CommandHandler and any @CommandAuthorize "
                        + "directly on the concrete service method in " + target.getName()
                        + ". Unsupported declaration on " + method.toGenericString());
            }

            if (!handler) {
                throw new BeanCreationException(beanName, "@CommandAuthorize requires @CommandHandler on " + method);
            }

            handlers.add(method);
        };

        // Include abstract interface declarations even when a superclass supplies the implementation.
        for (var contract : ClassUtils.getAllInterfacesForClassAsSet(target)) {
            ReflectionUtils.doWithMethods(contract, inspect, ReflectionUtils.USER_DECLARED_METHODS);
        }

        ReflectionUtils.doWithMethods(target, inspect, ReflectionUtils.USER_DECLARED_METHODS);
        return handlers;
    }

    private CommandMethods() {
    }
}
