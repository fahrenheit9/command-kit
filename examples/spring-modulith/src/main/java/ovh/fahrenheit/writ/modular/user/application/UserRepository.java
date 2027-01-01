package ovh.fahrenheit.writ.modular.user.application;

import ovh.fahrenheit.writ.modular.user.domain.UserId;

public interface UserRepository {

    void insert(UserId id, String name);
}
