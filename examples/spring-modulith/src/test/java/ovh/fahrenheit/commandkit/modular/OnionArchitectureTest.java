package ovh.fahrenheit.commandkit.modular;

import com.tngtech.archunit.core.importer.ClassFileImporter;
import org.junit.jupiter.api.Test;
import org.springframework.modulith.NamedInterface;
import ovh.fahrenheit.commandkit.modular.order.domain.OrderId;
import ovh.fahrenheit.commandkit.modular.user.domain.UserId;

import static com.tngtech.archunit.core.domain.JavaClass.Predicates.equivalentTo;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAnyPackage;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.assertj.core.api.Assertions.assertThat;

class OnionArchitectureTest {

    @Test
    void onlyIdentitiesAreExposedFromDomainPackages() {
        // Arrange
        var root = ModularDemo.class.getPackageName();
        var domain = resideInAnyPackage(root + ".*.domain..");

        // Act
        var types = new ClassFileImporter().importPackages(root).that(domain);

        // Assert
        assertThat(types).noneMatch(type -> type.getPackage().isAnnotatedWith(NamedInterface.class));
        assertThat(types).filteredOn(type -> type.isAnnotatedWith(NamedInterface.class))
                .extracting(type -> type.getName())
                .containsExactlyInAnyOrder(UserId.class.getName(), OrderId.class.getName());
    }

    @Test
    void dependenciesPointInwards() {
        // Arrange
        var root = ModularDemo.class.getPackageName();
        var domain = root + ".*.domain..";

        // Act
        var model = new ClassFileImporter().importPackages(root);

        // Assert
        classes().that().resideInAPackage(domain)
                .and().doNotHaveSimpleName("package-info")
                .should().onlyDependOnClassesThat(resideInAnyPackage("java.lang..", "java.util..", domain)
                        .or(equivalentTo(NamedInterface.class)))
                .check(model);

        noClasses().that().resideInAPackage(root + ".*.application..")
                .should().dependOnClassesThat()
                .resideInAnyPackage(root + ".*.infrastructure..", "org.springframework.jdbc..", "java.sql..")
                .check(model);
    }
}
