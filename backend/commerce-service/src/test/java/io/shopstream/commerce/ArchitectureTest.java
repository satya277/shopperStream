package io.shopstream.commerce;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.*;
import com.tngtech.archunit.lang.ArchRule;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

@AnalyzeClasses(packages = "io.shopstream.commerce", importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {
    @ArchTest static final ArchRule applicationOwnsPorts = noClasses().that().resideInAPackage("..application..")
            .should().dependOnClassesThat().resideInAnyPackage("org.springframework..", "jakarta.persistence..",
                    "..persistence..", "..web..", "..wiring..", "io.micrometer..");
    @ArchTest static final ArchRule catalogIsIndependent = noClasses().that().resideInAPackage("..catalog..")
            .should().dependOnClassesThat().resideInAPackage("..ordering..");
    @ArchTest static final ArchRule orderingIsIndependent = noClasses().that().resideInAPackage("..ordering..")
            .should().dependOnClassesThat().resideInAPackage("..catalog..");
    @ArchTest static final ArchRule httpUsesPorts = noClasses().that().resideInAPackage("..web..")
            .should().dependOnClassesThat().resideInAnyPackage("..persistence..", "jakarta.persistence..", "org.springframework.jdbc..");
    @ArchTest static final ArchRule noModuleCycles = slices().matching("io.shopstream.commerce.(*)..").should().beFreeOfCycles();
}
