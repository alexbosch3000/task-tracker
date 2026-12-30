package io.github.alexbosch3000.tasktracker;

import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAPackage;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchRule;
import io.github.alexbosch3000.tasktracker.fixture.domain.UsesJdbc;
import io.github.alexbosch3000.tasktracker.fixture.domain.UsesSpring;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.modulith.core.ApplicationModules;

/** The table "Packages of the backend" of docs/architecture.md. */
class ModularityTest {

    private static final String ROOT = TaskTrackerApplication.class.getPackageName();

    /** Everything of Java except JDBC, and the domain itself. */
    private static ArchRule pureJava(String domain) {
        return classes().that().resideInAPackage(domain + "..").should().onlyDependOnClassesThat(
                resideInAPackage("java..").and(DescribedPredicate.not(resideInAPackage("java.sql..")))
                        .or(resideInAPackage(domain + "..")))
                // Step 1.2 writes the first class.
                .allowEmptyShould(true);
    }

    @Test
    void eachPackageUsesOnlyThoseItMay() {
        ApplicationModules modules = ApplicationModules.of(TaskTrackerApplication.class);
        assertThat(modules.stream().map(module -> module.getIdentifier().toString())).contains("command", "platform");
        modules.verify();
    }

    @Test
    void theDomainIsPureJava() {
        pureJava(ROOT + ".domain").check(new ClassFileImporter()
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS).importPackages(ROOT));
    }

    @ParameterizedTest
    @ValueSource(classes = {UsesSpring.class, UsesJdbc.class})
    void aDomainThatIsNotPureJavaIsRefused(Class<?> wrong) {
        assertThatThrownBy(() -> pureJava(ROOT + ".fixture.domain").check(new ClassFileImporter().importClasses(wrong)))
                .isInstanceOf(AssertionError.class).hasMessageContaining(wrong.getSimpleName());
    }
}
