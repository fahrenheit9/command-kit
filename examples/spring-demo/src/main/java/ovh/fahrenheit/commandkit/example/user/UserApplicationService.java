package ovh.fahrenheit.commandkit.example.user;

import ovh.fahrenheit.commandkit.core.CommandHandler;
import ovh.fahrenheit.commandkit.example.user.command.CreateUserCommand;
import ovh.fahrenheit.commandkit.example.user.command.DeleteUserCommand;
import ovh.fahrenheit.commandkit.example.user.command.RegisterUserCommand;
import ovh.fahrenheit.commandkit.example.user.command.RenameUserCommand;

import java.util.UUID;

public class UserApplicationService {

    private final UserRepository users;

    public UserApplicationService(UserRepository users) {
        this.users = users;
    }

    @CommandHandler
    public UserId handle(CreateUserCommand command) {
        var id = new UserId(UUID.randomUUID());

        users.add(new User(id, command.name()));

        return id;
    }

    @CommandHandler
    public UserId handle(RegisterUserCommand command) {
        var id = new UserId(UUID.randomUUID());

        users.register(new User(id, command.name()), command.email());

        return id;
    }

    @CommandHandler
    public void handle(RenameUserCommand command) {
        users.rename(command.id(), command.name());
    }

    @CommandHandler
    public void handle(DeleteUserCommand command) {
        users.delete(command.id());
    }
}
