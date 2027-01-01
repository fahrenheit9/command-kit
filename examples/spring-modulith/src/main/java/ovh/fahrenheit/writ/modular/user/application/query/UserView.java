package ovh.fahrenheit.writ.modular.user.application.query;

import ovh.fahrenheit.writ.modular.user.domain.UserId;

public record UserView(UserId id, String name) {
}
