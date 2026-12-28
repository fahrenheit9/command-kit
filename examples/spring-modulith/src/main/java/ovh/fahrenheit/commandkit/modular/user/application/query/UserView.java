package ovh.fahrenheit.commandkit.modular.user.application.query;

import ovh.fahrenheit.commandkit.modular.user.domain.UserId;

public record UserView(UserId id, String name) {
}
