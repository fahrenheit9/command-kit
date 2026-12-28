package ovh.fahrenheit.commandkit.modular.user.application;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ovh.fahrenheit.commandkit.core.CommandHandler;
import ovh.fahrenheit.commandkit.modular.user.domain.UserId;

import java.util.UUID;

@Service
public class UserApplicationService {

    private final UserRepository users;

    UserApplicationService(UserRepository users) {
        this.users = users;
    }

    @CommandHandler
    @Transactional
    public UserId handle(CreateUserCommand command) {
        var id = new UserId(UUID.randomUUID());
        users.insert(id, command.name());

        return id;
    }
}
