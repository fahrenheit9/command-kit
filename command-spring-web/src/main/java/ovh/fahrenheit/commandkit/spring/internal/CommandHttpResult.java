package ovh.fahrenheit.commandkit.spring.internal;

import org.springframework.http.HttpStatus;
import ovh.fahrenheit.commandkit.core.NoResult;

/** Shared success contract for MVC and OpenAPI, independent of the value returned on any one attempt. */
public final class CommandHttpResult {

    private CommandHttpResult() {
    }

    @SuppressWarnings("removal")
    public static HttpStatus status(Class<?> declaredType) {
        return declaredType == Void.class || declaredType == NoResult.class ? HttpStatus.NO_CONTENT : HttpStatus.OK;
    }
}
