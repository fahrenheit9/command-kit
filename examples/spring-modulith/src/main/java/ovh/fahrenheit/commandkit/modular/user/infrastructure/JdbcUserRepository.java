package ovh.fahrenheit.commandkit.modular.user.infrastructure;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import ovh.fahrenheit.commandkit.modular.user.application.UserRepository;
import ovh.fahrenheit.commandkit.modular.user.application.query.UserQueryService;
import ovh.fahrenheit.commandkit.modular.user.application.query.UserView;
import ovh.fahrenheit.commandkit.modular.user.domain.UserId;

import java.util.Optional;

@Repository
class JdbcUserRepository implements UserRepository, UserQueryService {

    private final JdbcClient jdbc;

    JdbcUserRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void insert(UserId id, String name) {
        jdbc.sql("insert into app_users (id, name) values (?, ?)")
                .params(id.value(), name)
                .update();
    }

    @Override
    public Optional<UserView> findById(UserId id) {
        return jdbc.sql("select name from app_users where id = ?")
                .param(id.value())
                .query(String.class)
                .optional()
                .map(name -> new UserView(id, name));
    }
}
