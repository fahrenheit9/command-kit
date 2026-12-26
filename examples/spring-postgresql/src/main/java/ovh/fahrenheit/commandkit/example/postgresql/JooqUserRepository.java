package ovh.fahrenheit.commandkit.example.postgresql;

import org.jooq.DSLContext;
import ovh.fahrenheit.commandkit.example.user.EmailAlreadyUsedException;
import ovh.fahrenheit.commandkit.example.user.User;
import ovh.fahrenheit.commandkit.example.user.UserId;
import ovh.fahrenheit.commandkit.example.user.UserNotFoundException;
import ovh.fahrenheit.commandkit.example.user.UserRepository;

import java.util.List;
import java.util.Optional;

import static ovh.fahrenheit.commandkit.example.postgresql.generated.tables.DemoUsers.DEMO_USERS;

final class JooqUserRepository implements UserRepository {

    private final DSLContext sql;

    JooqUserRepository(DSLContext sql) {
        this.sql = sql;
    }

    @Override
    public void add(User user) {
        register(user, null);
    }

    @Override
    public Optional<User> findByEmail(String email) {
        return sql.select(DEMO_USERS.ID, DEMO_USERS.NAME)
                .from(DEMO_USERS)
                .where(DEMO_USERS.EMAIL.eq(email))
                .fetchOptional(row -> new User(new UserId(row.value1()), row.value2()));
    }

    @Override
    public void register(User user, String email) {
        int inserted = sql.insertInto(DEMO_USERS)
                .set(DEMO_USERS.ID, user.id().value())
                .set(DEMO_USERS.NAME, user.name())
                .set(DEMO_USERS.EMAIL, email)
                .onConflict(DEMO_USERS.EMAIL)
                .doNothing()
                .execute();

        if (inserted == 0) {
            throw new EmailAlreadyUsedException();
        }
    }

    @Override
    public void rename(UserId id, String name) {
        int updated = sql.update(DEMO_USERS)
                .set(DEMO_USERS.NAME, name)
                .where(DEMO_USERS.ID.eq(id.value()))
                .execute();

        if (updated == 0) {
            throw new UserNotFoundException(id);
        }
    }

    @Override
    public void delete(UserId id) {
        int deleted = sql.deleteFrom(DEMO_USERS)
                .where(DEMO_USERS.ID.eq(id.value()))
                .execute();

        if (deleted == 0) {
            throw new UserNotFoundException(id);
        }
    }

    @Override
    public List<User> findAll() {
        return sql.select(DEMO_USERS.ID, DEMO_USERS.NAME)
                .from(DEMO_USERS)
                .orderBy(DEMO_USERS.CREATED_ORDER)
                .fetch(row -> new User(new UserId(row.value1()), row.value2()));
    }
}
