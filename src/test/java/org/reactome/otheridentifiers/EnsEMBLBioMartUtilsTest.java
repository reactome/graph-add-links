package org.reactome.otheridentifiers;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;

/**
 * saveFile replaces the file rather than appending to it, so downloading again never duplicates rows.
 */
public class EnsEMBLBioMartUtilsTest {

    @TempDir
    Path tempDir;

    @Test
    public void savesOnlyLinesWithAnIdentifier() throws IOException {
        Path filePath = tempDir.resolve("species_uniprot");

        EnsEMBLBioMartUtils.saveFile(filePath, Arrays.asList(
            "G1\tT1\tP1\tQ1",
            "G2\tT2\tP2\t",
            "G3\tT3\tP3"
        ));

        assertThat(Files.readAllLines(filePath), contains("G1\tT1\tP1\tQ1"));
    }

    @Test
    public void replacesAnExistingFile() throws IOException {
        Path filePath = tempDir.resolve("species_uniprot");
        Files.write(filePath, Collections.singletonList("OLD\tOLD\tOLD\tOLD"));

        EnsEMBLBioMartUtils.saveFile(filePath, Arrays.asList("G1\tT1\tP1\tQ1", "G2\tT2\tP2\tQ2"));
        EnsEMBLBioMartUtils.saveFile(filePath, Arrays.asList("G1\tT1\tP1\tQ1", "G2\tT2\tP2\tQ2"));

        assertThat(Files.readAllLines(filePath), contains("G1\tT1\tP1\tQ1", "G2\tT2\tP2\tQ2"));
    }

    @Test
    public void createsMissingDirectoryAndLeavesNoTemporaryFile() throws IOException {
        Path filePath = tempDir.resolve("biomart").resolve("species_uniprot");

        EnsEMBLBioMartUtils.saveFile(filePath, Collections.singletonList("G1\tT1\tP1\tQ1"));

        try (Stream<Path> files = Files.list(filePath.getParent())) {
            List<Path> temporaryFiles = files.filter(path -> path.toString().endsWith(".tmp"))
                .collect(Collectors.toList());
            assertThat(temporaryFiles, empty());
        }
        assertThat(Files.readAllLines(filePath), contains("G1\tT1\tP1\tQ1"));
    }
}
