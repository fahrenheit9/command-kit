package ovh.fahrenheit.commandkit.modular.user.application.query;

import ovh.fahrenheit.commandkit.modular.user.domain.UserId;

import java.util.Optional;

public interface UserQueryService {

    Optional<UserView> findById(UserId id);
}
