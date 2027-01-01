package ovh.fahrenheit.writ.example.web;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import ovh.fahrenheit.writ.example.user.User;
import ovh.fahrenheit.writ.example.user.UserRepository;

import java.util.List;

@RestController
class UserController {

    private final UserRepository users;

    UserController(UserRepository users) {
        this.users = users;
    }

    @GetMapping("/users")
    public List<User> users() {
        return users.findAll();
    }
}
