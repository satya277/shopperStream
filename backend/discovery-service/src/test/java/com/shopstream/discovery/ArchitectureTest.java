package com.shopstream.discovery;

import com.tngtech.archunit.core.importer.*;
import org.junit.jupiter.api.Test;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.*;

class ArchitectureTest {
    @Test void applicationOwnsPortsAndWebDoesNotTouchAdapters() {
        var classes = new ClassFileImporter().withImportOption(new ImportOption.DoNotIncludeTests())
                .importPackages("com.shopstream.discovery");
        noClasses().that().resideInAPackage("..application..").should().dependOnClassesThat()
                .resideInAnyPackage("..adapter..","..web..","org.springframework..","java.sql..","javax.sql..",
                        "io.micrometer..","com.fasterxml.jackson..","jakarta..").check(classes);
        noClasses().that().resideInAPackage("..web..").should().dependOnClassesThat()
                .resideInAnyPackage("..adapter..","java.sql..","org.springframework.jdbc..").check(classes);
        noClasses().should().dependOnClassesThat().resideInAnyPackage("com.shopstream.commerce..","io.shopstream.commerce..").check(classes);
    }
}
