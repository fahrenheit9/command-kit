package ovh.fahrenheit.commandkit.example.infrastructure;

import ovh.fahrenheit.commandkit.example.user.EmailAlreadyUsedException;
import ovh.fahrenheit.commandkit.example.user.User;
import ovh.fahrenheit.commandkit.example.user.UserId;
import ovh.fahrenheit.commandkit.example.user.UserNotFoundException;
import ovh.fahrenheit.commandkit.example.user.UserRepository;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public final class InMemoryUserRepository implements UserRepository {

    private final Map<UserId, Entry> users = new LinkedHashMap<>();

    @Override
    public synchronized void add(User user) {
        users.put(user.id(), new Entry(user, null));
    }

    @Override
    public synchronized Optional<User> findByEmail(String email) {
        return users.values().stream()
                .filter(entry -> entry.email() != null && entry.email().equals(email))
                .map(Entry::user)
                .findFirst();
    }

    @Override
    public synchronized void register(User user, String email) {
        if (findByEmail(email).isPresent()) {
            throw new EmailAlreadyUsedException();
        }

        users.put(user.id(), new Entry(user, email));
    }

    @Override
    public synchronized void rename(UserId id, String name) {
        var entry = users.get(id);

        if (entry == null) {
            throw new UserNotFoundException(id);
        }

        users.put(id, new Entry(new User(id, name), entry.email()));
    }

    @Override
    public synchronized void delete(UserId id) {
        if (users.remove(id) == null) {
            throw new UserNotFoundException(id);
        }
    }

    @Override
    public synchronized List<User> findAll() {
        return users.values().stream().map(Entry::user).toList();
    }

    private record Entry(User user, String email) {
    }
}
