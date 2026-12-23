package com.go.go.chat;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.Test;

class ChatModuleBoundaryTest {

    private static final JavaClasses MAIN_CLASSES = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages("com.go.go");

    @Test
    void nonChatModulesMustNotDependOnInternalChatPackages() {
        noClasses()
                .that()
                .resideOutsideOfPackage("com.go.go.chat..")
                .should()
                .dependOnClassesThat()
                .resideInAnyPackage(
                        "com.go.go.chat.config..",
                        "com.go.go.chat.controller..",
                        "com.go.go.chat.dto..",
                        "com.go.go.chat.entities..",
                        "com.go.go.chat.enums..",
                        "com.go.go.chat.listener..",
                        "com.go.go.chat.policy..",
                        "com.go.go.chat.repository..",
                        "com.go.go.chat.service..",
                        "com.go.go.chat.websocket..")
                .allowEmptyShould(true)
                .check(MAIN_CLASSES);
    }

    @Test
    void coreModulesMustNotDependOnMongoDbDirectly() {
        noClasses()
                .that()
                .resideInAnyPackage(
                        "com.go.go.auth..",
                        "com.go.go.project..",
                        "com.go.go.Issue..",
                        "com.go.go.sprint..",
                        "com.go.go.Epic..",
                        "com.go.go.report..",
                        "com.go.go.comment..",
                        "com.go.go.activity..")
                .should()
                .dependOnClassesThat()
                .resideInAnyPackage(
                        "org.springframework.data.mongodb..",
                        "com.mongodb..")
                .allowEmptyShould(true)
                .check(MAIN_CLASSES);
    }

    @Test
    void chatModuleMustNotDependOnCoreEntitiesRepositoriesOrImpls() {
        noClasses()
                .that()
                .resideInAPackage("com.go.go.chat..")
                .should()
                .dependOnClassesThat()
                .resideInAnyPackage(
                        "com.go.go.auth.entities..",
                        "com.go.go.auth.repositories..",
                        "com.go.go.auth.services.impl..",
                        "com.go.go.project.entity..",
                        "com.go.go.project.repository..",
                        "com.go.go.project.service..",
                        "com.go.go.Issue..",
                        "com.go.go.sprint..",
                        "com.go.go.Epic..",
                        "com.go.go.report..",
                        "com.go.go.comment..",
                        "com.go.go.activity..",
                        "org.springframework.data.jpa..",
                        "jakarta.persistence..")
                .allowEmptyShould(true)
                .check(MAIN_CLASSES);
    }

    @Test
    void chatPublicContractMustNotExposeMongoDocuments() {
        noClasses()
                .that()
                .resideInAPackage("com.go.go.chat.contract..")
                .or()
                .haveFullyQualifiedName("com.go.go.chat.ChatRoomQueryService")
                .should()
                .dependOnClassesThat()
                .resideInAPackage("com.go.go.chat.entities..")
                .allowEmptyShould(true)
                .check(MAIN_CLASSES);
    }
}
