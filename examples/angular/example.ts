import type { CommandService } from './command.service';
import { CreateUser, DeleteUser } from './generated/commands';

export function createUser(commands: CommandService) {
    const cmd = new CreateUser();
    cmd.name = 'Toto';

    return commands.execute(cmd);
}

export function deleteUser(commands: CommandService, id: string, key: string) {
    const cmd = new DeleteUser();
    cmd.id = { value: id };

    return commands.execute(cmd, { idempotencyKey: key });
}
