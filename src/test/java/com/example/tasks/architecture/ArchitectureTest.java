package com.example.tasks.architecture;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import io.qameta.allure.Epic;
import io.qameta.allure.Feature;

@Epic("Task service")
@Feature("Architecture")
@AnalyzeClasses(
        packages = "com.example.tasks",
        importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {

    @ArchTest static final ArchRule layers = ArchitectureRules.LAYERS;

    @ArchTest static final ArchRule categoryLayers = ArchitectureRules.CATEGORY_LAYERS;

    @ArchTest
    static final ArchRule entitiesOnlyInRepository = ArchitectureRules.ENTITIES_ONLY_IN_REPOSITORY;

    @ArchTest
    static final ArchRule entitiesArePackagePrivate =
            ArchitectureRules.ENTITIES_ARE_PACKAGE_PRIVATE;

    @ArchTest
    static final ArchRule springDataInterfacesArePackagePrivate =
            ArchitectureRules.SPRING_DATA_INTERFACES_ARE_PACKAGE_PRIVATE;

    @ArchTest static final ArchRule noWebTypesBelowApi = ArchitectureRules.NO_WEB_TYPES_BELOW_API;

    @ArchTest static final ArchRule apiHasNoPersistence = ArchitectureRules.API_HAS_NO_PERSISTENCE;

    @ArchTest
    static final ArchRule noDomainExceptionsInRepository =
            ArchitectureRules.NO_DOMAIN_EXCEPTIONS_IN_REPOSITORY;

    @ArchTest
    static final ArchRule statusEnumIsFrameworkFree =
            ArchitectureRules.STATUS_ENUM_IS_FRAMEWORK_FREE;

    @ArchTest
    static final ArchRule repositoryDoesNotDependOnErrors =
            ArchitectureRules.REPOSITORY_DOES_NOT_DEPEND_ON_ERRORS;

    @ArchTest
    static final ArchRule springDataPagingStaysInRepository =
            ArchitectureRules.SPRING_DATA_PAGING_STAYS_IN_REPOSITORY;

    @ArchTest
    static final ArchRule idempotencyIsTaskAgnostic =
            ArchitectureRules.IDEMPOTENCY_IS_TASK_AGNOSTIC;
}
