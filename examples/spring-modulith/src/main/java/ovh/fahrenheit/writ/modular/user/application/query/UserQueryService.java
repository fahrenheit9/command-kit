package ovh.fahrenheit.writ.modular.user.application.query;

import ovh.fahrenheit.writ.modular.user.domain.UserId;

import java.util.Optional;

public interface UserQueryService {

    Optional<UserView> findById(UserId id);
}
