package pl.descgen.bootstrap;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** The hexagon's dependency rules, checked on every build. */
class ArchitectureTest {

    private static JavaClasses classes;

    @BeforeAll
    static void importClasses() {
        classes = new ClassFileImporter()
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                // the core test fixtures arrive as a test-jar, which the predefined option does not catch
                .withImportOption(location -> !location.contains("-tests.jar") && !location.contains("/test-classes/"))
                .importPackages("pl.descgen");
    }

    @Test
    void coreDependsOnlyOnTheJdkAndJspecify() {
        classes().that().resideInAPackage("pl.descgen.core..")
                .should().onlyDependOnClassesThat()
                .resideInAnyPackage("pl.descgen.core..", "java..", "org.jspecify..")
                .check(classes);
    }

    @Test
    void adaptersDoNotDependOnEachOther() {
        slices().matching("pl.descgen.(persistence|llm|media|categories|rest|ui)..")
                .should().notDependOnEachOther()
                .check(classes);
    }

    @Test
    void onlyTheBootstrapModuleWiresAdapters() {
        noClasses().that().resideOutsideOfPackage("pl.descgen.bootstrap..")
                .should().dependOnClassesThat().resideInAPackage("pl.descgen.bootstrap..")
                .check(classes);
    }

    @Test
    void domainPackagesDoNotReachIntoTheApplicationLayer() {
        noClasses().that().resideInAnyPackage("pl.descgen.core.product..", "pl.descgen.core.description..",
                        "pl.descgen.core.template..", "pl.descgen.core.category..", "pl.descgen.core.llm..",
                        "pl.descgen.core.prompt..", "pl.descgen.core.extraction..", "pl.descgen.core.job..")
                .should().dependOnClassesThat().resideInAPackage("pl.descgen.core.application..")
                .check(classes);
    }

    @Test
    void noFieldInjection() {
        noClasses().should().dependOnClassesThat()
                .haveFullyQualifiedName("org.springframework.beans.factory.annotation.Autowired")
                .check(classes);
    }

    @Test
    void noLegacyDateTypes() {
        noClasses().should().dependOnClassesThat().haveFullyQualifiedName("java.util.Date").check(classes);
    }
}
