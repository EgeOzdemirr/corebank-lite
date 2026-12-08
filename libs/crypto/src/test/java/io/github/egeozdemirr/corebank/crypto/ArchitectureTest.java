package io.github.egeozdemirr.corebank.crypto;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

/**
 * The library is shared by every service that protects personal data (ADR-0001), so it may know nothing of them:
 * no service, no domain, no Spring. It uses the JDK and Tink, and nothing else.
 */
@AnalyzeClasses(packagesOf = ArchitectureTest.class, importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {

    @ArchTest
    static final ArchRule DEPENDS_ON_THE_JDK_AND_TINK_ONLY = classes()
            .that().resideInAPackage("io.github.egeozdemirr.corebank.crypto..")
            .should().onlyDependOnClassesThat()
            .resideInAnyPackage("io.github.egeozdemirr.corebank.crypto..", "java..", "com.google.crypto.tink..");
}
