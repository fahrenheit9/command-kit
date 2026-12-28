package ovh.fahrenheit.commandkit.modular.user.application;

import ovh.fahrenheit.commandkit.modular.user.domain.UserId;

public interface UserRepository {

    void insert(UserId id, String name);
}
