package ovh.fahrenheit.commandkit.example.user;

import java.util.List;
import java.util.Optional;

public interface UserRepository {

    void add(User user);

    Optional<User> findByEmail(String email);

    void register(User user, String email);

    void rename(UserId id, String name);

    void delete(UserId id);

    List<User> findAll();
}
