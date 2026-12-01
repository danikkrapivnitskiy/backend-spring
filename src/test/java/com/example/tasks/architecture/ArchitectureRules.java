package com.example.tasks.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.Architectures.layeredArchitecture;

import com.example.tasks.exception.ApplicationException;
import com.tngtech.archunit.lang.ArchRule;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.repository.Repository;

/**
 * The layering rules of the feature modules (task, category), written as executable documentation.
 * Package patterns are relative ({@code ..task.api..}) so the same rules run against the fixtures
 * in {@code archfixture} that prove each rule fails when violated.
 */
final class ArchitectureRules {

    private ArchitectureRules() {}

    static final ArchRule LAYERS =
            layeredArchitecture()
                    .consideringAllDependencies()
                    .layer("api")
                    .definedBy("..task.api..")
                    .layer("service")
                    .definedBy("..task.service..")
                    .layer("repository")
                    .definedBy("..task.repository..")
                    .whereLayer("api")
                    .mayNotBeAccessedByAnyLayer()
                    .whereLayer("service")
                    .mayOnlyBeAccessedByLayers("api")
                    .whereLayer("repository")
                    .mayOnlyBeAccessedByLayers("service");

    // Same shape for category; its service is also read by the task service (category existence
    // check)
    static final ArchRule CATEGORY_LAYERS =
            layeredArchitecture()
                    .consideringAllDependencies()
                    .layer("api")
                    .definedBy("..category.api..")
                    .layer("service")
                    .definedBy("..category.service..")
                    .layer("repository")
                    .definedBy("..category.repository..")
                    .layer("taskService")
                    .definedBy("..task.service..")
                    .whereLayer("api")
                    .mayNotBeAccessedByAnyLayer()
                    .whereLayer("service")
                    .mayOnlyBeAccessedByLayers("api", "taskService")
                    .whereLayer("repository")
                    .mayOnlyBeAccessedByLayers("service");

    static final ArchRule ENTITIES_ONLY_IN_REPOSITORY =
            classes()
                    .that()
                    .areAnnotatedWith(jakarta.persistence.Entity.class)
                    .should()
                    .resideInAPackage("..task.repository..")
                    .because("entities must not leak out of the persistence layer");

    static final ArchRule ENTITIES_ARE_PACKAGE_PRIVATE =
            classes()
                    .that()
                    .areAnnotatedWith(jakarta.persistence.Entity.class)
                    .should()
                    .bePackagePrivate()
                    .because("the compiler then enforces the entity boundary");

    static final ArchRule SPRING_DATA_INTERFACES_ARE_PACKAGE_PRIVATE =
            classes()
                    .that()
                    .areAssignableTo(Repository.class)
                    .should()
                    .bePackagePrivate()
                    .because("only the TaskRepository facade may be public");

    static final ArchRule NO_WEB_TYPES_BELOW_API =
            noClasses()
                    .that()
                    .resideInAnyPackage(
                            "..task.service..",
                            "..task.repository..",
                            "..category.service..",
                            "..category.repository..")
                    .should()
                    .dependOnClassesThat()
                    .resideInAnyPackage(
                            "org.springframework.web..",
                            "org.springframework.http..",
                            "jakarta.servlet..")
                    .because("service and repository must stay free of HTTP concerns");

    static final ArchRule API_HAS_NO_PERSISTENCE =
            noClasses()
                    .that()
                    .resideInAnyPackage("..task.api..", "..category.api..")
                    .should()
                    .dependOnClassesThat()
                    .resideInAnyPackage("jakarta.persistence..", "org.springframework.data..")
                    .because("the API sees records, never persistence types");

    static final ArchRule NO_DOMAIN_EXCEPTIONS_IN_REPOSITORY =
            noClasses()
                    .that()
                    .areAssignableTo(ApplicationException.class)
                    .should()
                    .resideInAPackage("..task.repository..");

    static final ArchRule REPOSITORY_DOES_NOT_DEPEND_ON_ERRORS =
            noClasses()
                    .that()
                    .resideInAnyPackage(
                            "..task.repository..", "..category.repository..", "..user.repository..")
                    .should()
                    .dependOnClassesThat()
                    .resideInAPackage("..exception..")
                    .because(
                            "the facade returns Optional/boolean; the service decides which domain exception to throw");

    static final ArchRule SPRING_DATA_PAGING_STAYS_IN_REPOSITORY =
            noClasses()
                    .that()
                    .resideOutsideOfPackage("..task.repository..")
                    .should()
                    .dependOnClassesThat()
                    .belongToAnyOf(Page.class, Pageable.class, Slice.class)
                    .because(
                            "the service and API see PageResponse, never Spring Data paging types");

    static final ArchRule STATUS_ENUM_IS_FRAMEWORK_FREE =
            classes()
                    .that()
                    .haveSimpleName("TaskStatus")
                    .should()
                    .onlyDependOnClassesThat()
                    .resideInAnyPackage("java..", "..task")
                    .because("the transition table is pure domain");

    static final ArchRule IDEMPOTENCY_IS_TASK_AGNOSTIC =
            noClasses()
                    .that()
                    .resideInAPackage("..idempotency..")
                    .should()
                    .dependOnClassesThat()
                    .resideInAnyPackage(
                            "..task..",
                            "org.springframework.web..",
                            "org.springframework.http..",
                            "jakarta.servlet..")
                    .because(
                            "the component wraps any create action; the caller passes the work and maps the HTTP response");
}
