package ovh.fahrenheit.commandkit.spring;

import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.context.expression.BeanFactoryResolver;
import org.springframework.expression.spel.standard.SpelExpressionParser;
import org.springframework.expression.spel.support.StandardEvaluationContext;
import org.springframework.security.access.PermissionEvaluator;
import org.springframework.security.access.expression.SecurityExpressionRoot;
import org.springframework.security.access.hierarchicalroles.RoleHierarchy;
import org.springframework.security.authentication.AuthenticationTrustResolverImpl;
import org.springframework.security.config.core.GrantedAuthorityDefaults;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.util.ClassUtils;
import ovh.fahrenheit.commandkit.core.Command;
import ovh.fahrenheit.commandkit.core.CommandAuthorizer;

import java.io.Serializable;

/** Loaded only for protected handlers when Spring Security is available. */
final class SpringCommandSecurity {

    private static final AuthenticationTrustResolverImpl TRUST = new AuthenticationTrustResolverImpl();

    private final BeanFactoryResolver resolver;

    private final RoleHierarchy hierarchy;

    private final PermissionEvaluator permissions;

    private final String rolePrefix;

    SpringCommandSecurity(ConfigurableListableBeanFactory beans) {
        resolver = new BeanFactoryResolver(beans);
        hierarchy = beans.getBeanProvider(RoleHierarchy.class).getIfAvailable();
        permissions = beans.getBeanProvider(PermissionEvaluator.class).getIfAvailable(DenyPermissions::new);
        rolePrefix = rolePrefix(beans);
    }

    CommandAuthorizer compile(String rule) {
        var expression = new SpelExpressionParser().parseExpression(rule);

        return command -> {
            var authentication = currentAuthentication();
            var root = new SecurityExpressionRoot<Command<?>>(() -> authentication, command) {
            };
            configure(root);

            var evaluation = new StandardEvaluationContext(root);
            evaluation.setBeanResolver(resolver);
            evaluation.setVariable("command", command);

            if (!Boolean.TRUE.equals(expression.getValue(evaluation))) {
                throw new CommandAccessDeniedException(false);
            }
        };
    }

    static CommandAuthorizer authenticated() {
        return command -> currentAuthentication();
    }

    static Authentication currentAuthentication() {
        var authentication = SecurityContextHolder.getContext().getAuthentication();

        if (!TRUST.isAuthenticated(authentication)) {
            throw new CommandAccessDeniedException(true);
        }

        return authentication;
    }

    ////////////////////
    // HELPER METHODS
    ////////////////////

    private static String rolePrefix(ConfigurableListableBeanFactory beans) {
        if (ClassUtils.isPresent("org.springframework.security.config.core.GrantedAuthorityDefaults",
                beans.getBeanClassLoader())) {
            var defaults = beans.getBeanProvider(GrantedAuthorityDefaults.class).getIfAvailable();

            if (defaults != null) {
                return defaults.getRolePrefix();
            }
        }

        return "ROLE_";
    }

    // Spring Security 7 also uses the root's prefix to normalize already-prefixed role arguments.
    @SuppressWarnings("deprecation")
    private void configure(SecurityExpressionRoot<Command<?>> root) {
        root.setDefaultRolePrefix(rolePrefix);
        if (hierarchy != null) {
            root.setRoleHierarchy(hierarchy);
        }

        root.setPermissionEvaluator(permissions);
    }

    // The framework fallback logs the permission target, which can include a command payload.
    private static final class DenyPermissions implements PermissionEvaluator {

        @Override
        public boolean hasPermission(Authentication authentication, Object target, Object permission) {
            return false;
        }

        @Override
        public boolean hasPermission(Authentication authentication, Serializable id, String type, Object permission) {
            return false;
        }
    }
}
