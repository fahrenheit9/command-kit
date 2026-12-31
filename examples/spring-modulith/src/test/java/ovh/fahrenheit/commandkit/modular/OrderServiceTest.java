package ovh.fahrenheit.commandkit.modular;

import org.junit.jupiter.api.Test;
import ovh.fahrenheit.commandkit.modular.order.domain.OrderService;
import ovh.fahrenheit.commandkit.modular.user.domain.UserId;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class OrderServiceTest {

    private static final UserId EXISTING_USER = new UserId(UUID.randomUUID());

    private static final UserId MISSING_USER = new UserId(UUID.randomUUID());

    @Test
    void eachOrderHasItsOwnIdentityAndBelongsToTheRequestedUser() {
        // Arrange
        var service = new OrderService(EXISTING_USER::equals);

        // Act
        var first = service.create(EXISTING_USER).orElseThrow();
        var second = service.create(EXISTING_USER).orElseThrow();

        // Assert
        assertThat(first.userId()).isEqualTo(EXISTING_USER);
        assertThat(second.userId()).isEqualTo(EXISTING_USER);
        assertThat(first.id().value()).isNotNull().isNotEqualTo(EXISTING_USER.value());
        assertThat(second.id().value()).isNotNull().isNotEqualTo(first.id().value());
    }

    @Test
    void missingUserCannotPlaceAnOrder() {
        // Arrange
        var service = new OrderService(EXISTING_USER::equals);

        // Act
        var order = service.create(MISSING_USER);

        // Assert
        assertThat(order).isEmpty();
    }
}
