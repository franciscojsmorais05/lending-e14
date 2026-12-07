package lending.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

/**
 * Boundary verification (ArchUnit). It reads the compiled main classes, not the tests,
 * and fails on any dependency listed below, whether it comes from an import, a field, a parameter or a call.
 */
@AnalyzeClasses(packages = "lending", importOptions = ImportOption.DoNotIncludeTests.class)
class ModuleBoundaryTest {

    /** Issues may use only the catalog's public contract (CatalogQueries, ItemView). */
    @ArchTest
    static final ArchRule issuesDoNotUseCatalogInternals = noClasses()
            .that().resideInAPackage("lending.issues..")
            .should().dependOnClassesThat().resideInAPackage("lending.catalog.internal..")
            .because("catalog storage classes are internal to the catalog module");

    /** The catalog owns the item; it must not know about issues. */
    @ArchTest
    static final ArchRule catalogDoesNotDependOnIssues = noClasses()
            .that().resideInAPackage("lending.catalog..")
            .should().dependOnClassesThat().resideInAPackage("lending.issues..");

    /** The issue rule and the use case are plain Java: no Spring, no JDBC. */
    @ArchTest
    static final ArchRule issueRuleAndUseCaseHaveNoFrameworkOrSql = noClasses()
            .that().resideInAnyPackage("lending.issues.domain..", "lending.issues.application..")
            .should().dependOnClassesThat()
            .resideInAnyPackage("org.springframework..", "java.sql..", "javax.sql..", "lending.shared.jdbc..");

    /** The domain does not call outwards to the application layer or to adapters. */
    @ArchTest
    static final ArchRule domainDoesNotDependOnOuterLayers = noClasses()
            .that().resideInAPackage("lending.issues.domain..")
            .should().dependOnClassesThat()
            .resideInAnyPackage("lending.issues.application..", "lending.issues.infra..", "lending.issues.api..");
}
