package io.github.egeozdemirr.corebank.evidence;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

/**
 * The library is shared by the services that make evidence packs (ADR-0001), so it may know nothing of them: no
 * service, no domain, no Spring. It uses the JDK, PDFBox, Jackson and the field encryption of libs/crypto.
 */
@AnalyzeClasses(packagesOf = ArchitectureTest.class, importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {

    @ArchTest
    static final ArchRule KNOWS_NO_SERVICE_AND_NO_SPRING = classes()
            .that().resideInAPackage("io.github.egeozdemirr.corebank.evidence..")
            .should().onlyDependOnClassesThat()
            .resideInAnyPackage("io.github.egeozdemirr.corebank.evidence..", "java..", "javax.crypto..",
                    "io.github.egeozdemirr.corebank.crypto..", "org.apache.pdfbox..", "tools.jackson..");
}
