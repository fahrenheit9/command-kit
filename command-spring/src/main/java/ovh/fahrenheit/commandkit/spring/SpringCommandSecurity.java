package ovh.fahrenheit.commandkit.spring;

import org.springframework.beans.factory.BeanFactory;
import org.springframework.context.expression.BeanFactoryResolver;
import org.springframework.expression.spel.standard.SpelExpressionParser;
import org.springframework.expression.spel.support.StandardEvaluationContext;
import org.springframework.security.access.expression.SecurityExpressionRoot;
import org.springframework.security.authentication.AuthenticationTrustResolverImpl;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import ovh.fahrenheit.commandkit.core.Command;
import ovh.fahrenheit.commandkit.core.CommandAuthorizer;

/** Loaded only for protected handlers when Spring Security is available. */
final class SpringCommandSecurity {

    private static final AuthenticationTrustResolverImpl TRUST = new AuthenticationTrustResolverImpl();

    private SpringCommandSecurity() {
    }

    static CommandAuthorizer compile(String rule, BeanFactory beans) {
        var expression = new SpelExpressionParser().parseExpression(rule);
        var resolver = new BeanFactoryResolver(beans);

        return command -> {
            var authentication = currentAuthentication();
            var root = new SecurityExpressionRoot<Command<?>>(() -> authentication, command) {
            };
            var evaluation = new StandardEvaluationContext(root);
            evaluation.setBeanResolver(resolver);
            evaluation.setVariable("command", command);

            if (!Boolean.TRUE.equals(expression.getValue(evaluation))) {
                throw new CommandAccessDeniedException(false);
            }
        };
    }

    static Authentication currentAuthentication() {
        var authentication = SecurityContextHolder.getContext().getAuthentication();

        if (!TRUST.isAuthenticated(authentication)) {
            throw new CommandAccessDeniedException(true);
        }

        return authentication;
    }
}
