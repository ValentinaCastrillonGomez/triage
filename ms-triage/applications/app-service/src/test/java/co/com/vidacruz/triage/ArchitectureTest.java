package co.com.vidacruz.triage;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

@AnalyzeClasses(packages = "co.com.vidacruz.triage", importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {

    @ArchTest
    static final ArchRule dominioSinFrameworks = noClasses()
            .that().resideInAnyPackage("..model..", "..usecase..")
            .should().dependOnClassesThat().resideInAnyPackage(
                    "org.springframework..", "io.r2dbc..", "org.apache.kafka..", "jakarta.persistence..")
            .allowEmptyShould(true)
            .as("El dominio (model, usecase) no depende de frameworks ni de infraestructura");

    @ArchTest
    static final ArchRule dominioNoConoceInfraestructura = noClasses()
            .that().resideInAnyPackage("..model..", "..usecase..")
            .should().dependOnClassesThat().resideInAnyPackage("..infrastructure..", "..api..", "..r2dbc..")
            .allowEmptyShould(true)
            .as("El dominio no conoce los adaptadores");

    @ArchTest
    static final ArchRule modeloNoConoceCasosDeUso = noClasses()
            .that().resideInAPackage("..model..")
            .should().dependOnClassesThat().resideInAPackage("..usecase..")
            .allowEmptyShould(true);
}
