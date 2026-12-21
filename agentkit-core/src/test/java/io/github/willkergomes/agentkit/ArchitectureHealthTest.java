package io.github.willkergomes.agentkit;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Automated architecture governance, module isolation, and repository health checks.
 */
class ArchitectureHealthTest {

    private static final String BASE_PACKAGE = "io.github.willkergomes.agentkit";
    private static final int DEFAULT_LINE_CAP = 500;
    private static final Path REPO_ROOT = Path.of("..").toAbsolutePath().normalize();

    private static final JavaClasses CORE_CLASSES =
            new ClassFileImporter()
                    .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                    .importPackages(BASE_PACKAGE);

    @Test
    void coreMustNotDependOnFrameworksOrJdbc() {
        noClasses()
                .that()
                .resideInAPackage(BASE_PACKAGE + "..")
                .should()
                .dependOnClassesThat()
                .resideInAnyPackage(
                        "org.springframework..",
                        "io.quarkus..",
                        "dev.langchain4j..",
                        "com.fasterxml.jackson..",
                        "tools.jackson..",
                        "java.sql..")
                .allowEmptyShould(true)
                .check(CORE_CLASSES);
    }

    @Test
    void safetyMustStayIsolatedFromSiblings() {
        noClasses()
                .that()
                .resideInAPackage(BASE_PACKAGE + ".safety..")
                .should()
                .dependOnClassesThat()
                .resideInAnyPackage(BASE_PACKAGE + ".budget..", BASE_PACKAGE + ".structured..")
                .allowEmptyShould(true)
                .check(CORE_CLASSES);
    }

    @Test
    void budgetMustStayIsolatedFromSiblings() {
        noClasses()
                .that()
                .resideInAPackage(BASE_PACKAGE + ".budget..")
                .should()
                .dependOnClassesThat()
                .resideInAnyPackage(BASE_PACKAGE + ".safety..", BASE_PACKAGE + ".structured..")
                .allowEmptyShould(true)
                .check(CORE_CLASSES);
    }

    @Test
    void structuredMustStayIsolatedFromSiblings() {
        noClasses()
                .that()
                .resideInAPackage(BASE_PACKAGE + ".structured..")
                .should()
                .dependOnClassesThat()
                .resideInAnyPackage(BASE_PACKAGE + ".safety..", BASE_PACKAGE + ".budget..")
                .allowEmptyShould(true)
                .check(CORE_CLASSES);
    }

    @Test
    void governanceDocsAndSpecsMustExistAndAgentsMdMustStayCompact() throws IOException {
        Path agentsMd = REPO_ROOT.resolve("AGENTS.md");
        assertTrue(Files.isRegularFile(agentsMd), "AGENTS.md must exist");
        List<String> agentsLines = Files.readAllLines(agentsMd, StandardCharsets.UTF_8);
        assertTrue(
                agentsLines.size() < 50,
                "AGENTS.md must stay under 50 lines, found " + agentsLines.size());
        String agentsContent = String.join("\n", agentsLines);
        assertTrue(agentsContent.contains(".agents/"), "AGENTS.md must reference .agents/");
        assertTrue(
                agentsContent.contains("docs/SYNC_CONTEXT.md"),
                "AGENTS.md must reference docs/SYNC_CONTEXT.md");

        List<String> requiredFiles =
                List.of(
                        ".agents/ORCHESTRATOR_ARCHITECT.md",
                        ".agents/EXECUTOR.md",
                        "docs/ARCHITECTURE_DECISIONS.md",
                        "docs/SYNC_CONTEXT.md",
                        "specs/000-architecture-and-modules.md",
                        "specs/001-safety-spec.md",
                        "specs/002-budget-spec.md",
                        "specs/003-structured-spec.md",
                        "specs/004-adapters-spring-quarkus-spec.md");
        for (String relPath : requiredFiles) {
            Path file = REPO_ROOT.resolve(relPath);
            assertTrue(Files.isRegularFile(file), "Missing required file: " + relPath);
            assertTrue(
                    !Files.readString(file, StandardCharsets.UTF_8).isBlank(),
                    "Required file must not be blank: " + relPath);
        }
    }

    @Test
    void versionConstantMustMatchParentPom() throws IOException {
        String pom = Files.readString(REPO_ROOT.resolve("pom.xml"), StandardCharsets.UTF_8);
        Matcher matcher =
                Pattern.compile("<artifactId>agentkit-parent</artifactId>\\s*<version>([^<]+)</version>")
                        .matcher(pom);
        assertTrue(matcher.find(), "Could not locate agentkit-parent version in root pom.xml");
        assertEquals(matcher.group(1).trim(), AgentKitVersion.VERSION);
    }

    @Test
    void coreSourceFilesMustRespectLineCeiling() throws IOException {
        Path coreMain = Path.of("src/main/java").toAbsolutePath().normalize();
        assertTrue(Files.isDirectory(coreMain), "agentkit-core src/main/java must exist");
        try (Stream<Path> files = Files.walk(coreMain)) {
            List<Path> javaFiles = files.filter(p -> p.toString().endsWith(".java")).toList();
            for (Path file : javaFiles) {
                long lineCount = Files.readAllLines(file, StandardCharsets.UTF_8).size();
                assertTrue(
                        lineCount <= DEFAULT_LINE_CAP,
                        file.getFileName() + " has " + lineCount + " lines (cap: " + DEFAULT_LINE_CAP + ")");
            }
        }
    }
}
