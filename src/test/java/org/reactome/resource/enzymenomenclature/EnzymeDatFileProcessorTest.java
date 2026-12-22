package org.reactome.resource.enzymenomenclature;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

public class EnzymeDatFileProcessorTest {

    private Path tempDir;

    @BeforeEach
    public void createTempDir() throws IOException {
        tempDir = Files.createTempDirectory("enzyme-dat-test");
    }

    @AfterEach
    public void deleteTempDir() throws IOException {
        try (Stream<Path> paths = Files.walk(tempDir)) {
            paths.sorted(Comparator.reverseOrder()).forEach(path -> path.toFile().delete());
        }
    }

    @Test
    public void readsEveryAccessionOfAMultiEntryDRLineWithoutSurroundingSpaces() throws IOException {
        Path file = write(
            "ID   1.1.1.1",
            "DE   alcohol dehydrogenase.",
            "AN   aldehyde reductase.",
            "CA   (1) a primary alcohol + NAD(+) = an aldehyde + NADH + H(+).",
            "DR   P07327, ADH1A_HUMAN;  P28469, ADH1A_MACMU;  Q5RBP7, ADH1A_PONAB;",
            "DR   P49645, ADH1_APTAU ;  P06525, ADH1_ARATH ;",
            "//",
            "ID   1.1.1.2",
            "DE   alcohol dehydrogenase (NADP(+)).",
            "DR   P07327, ADH1A_HUMAN;  Q9UUN9, ALD2_SPOSA ;",
            "//"
        );

        Map<String, Set<String>> result = new EnzymeDatFileProcessor(file).getSourceToResourceIdentifiers();

        assertEquals(set("P07327", "P28469", "Q5RBP7", "P49645", "P06525", "Q9UUN9"), result.keySet());
        assertEquals(set("1.1.1.1", "1.1.1.2"), result.get("P07327"));
        assertEquals(set("1.1.1.1"), result.get("P28469"));
        assertEquals(set("1.1.1.1"), result.get("Q5RBP7"));
        assertEquals(set("1.1.1.2"), result.get("Q9UUN9"));
    }

    @Test
    public void refusesAnEmptyFile() throws IOException {
        Path file = write();

        assertThrows(IllegalStateException.class,
            () -> new EnzymeDatFileProcessor(file).getSourceToResourceIdentifiers());
    }

    @Test
    public void refusesAFileThatMapsNothing() throws IOException {
        Path file = write(
            "<html><body>Service unavailable</body></html>"
        );

        assertThrows(IllegalStateException.class,
            () -> new EnzymeDatFileProcessor(file).getSourceToResourceIdentifiers());
    }

    private Path write(String... lines) throws IOException {
        return Files.write(tempDir.resolve("enzyme.dat"), Arrays.asList(lines));
    }

    private static Set<String> set(String... values) {
        return new HashSet<>(Arrays.asList(values));
    }
}
