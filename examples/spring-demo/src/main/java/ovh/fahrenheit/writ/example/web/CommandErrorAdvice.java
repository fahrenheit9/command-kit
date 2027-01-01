package ovh.fahrenheit.writ.example.web;

import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import ovh.fahrenheit.writ.example.user.EmailAlreadyUsedException;
import ovh.fahrenheit.writ.example.user.UserNotFoundException;
import ovh.fahrenheit.writ.spring.web.CommandController;

@Order(0)
@RestControllerAdvice(assignableTypes = CommandController.class)
public class CommandErrorAdvice {

    @ExceptionHandler(EmailAlreadyUsedException.class)
    public ProblemDetail conflict() {
        return ProblemDetail.forStatus(HttpStatus.CONFLICT);
    }

    @ExceptionHandler(UserNotFoundException.class)
    public ProblemDetail unknownUser() {
        return ProblemDetail.forStatus(HttpStatus.NOT_FOUND);
    }
}
