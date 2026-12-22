package org.reactome.otheridentifiers;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.StringReader;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.is;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * BioMart responses keep only lines with an identifier, and saveFile replaces the file rather than appending to it,
 * so downloading again never duplicates rows.
 */
public class EnsEMBLBioMartUtilsTest {

    @TempDir
    Path tempDir;

    @Test
    public void keepsOnlyResponseLinesWithAnIdentifier() throws IOException {
        BufferedReader response = new BufferedReader(new StringReader(String.join("\n",
            "G1\tT1\tP1\tQ1",
            "G2\tT2\tP2\t",
            "G3\tT3\tP3",
            "G4\tT4\tP4\tQ4"
        )));

        assertThat(EnsEMBLBioMartUtils.getLinesWithIdentifier(response), contains("G1\tT1\tP1\tQ1", "G4\tT4\tP4\tQ4"));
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
            List<Path> temporaryFiles = files.filter(path -> path.toString().endsWith(".part"))
                .collect(Collectors.toList());
            assertThat(temporaryFiles, empty());
        }
        assertThat(Files.readAllLines(filePath), contains("G1\tT1\tP1\tQ1"));
    }

    @Test
    public void refusesAnEmptyResultAndKeepsTheExistingFile() throws IOException {
        Path filePath = tempDir.resolve("species_uniprot");
        Files.write(filePath, Collections.singletonList("G1\tT1\tP1\tQ1"));

        assertThrows(IOException.class, () -> EnsEMBLBioMartUtils.saveFile(filePath, Collections.emptyList()));

        assertThat(Files.readAllLines(filePath), contains("G1\tT1\tP1\tQ1"));
    }

    @Test
    public void savedFileHasDefaultPermissions() throws IOException {
        assumeTrue(FileSystems.getDefault().supportedFileAttributeViews().contains("posix"));

        // A file created with no explicit attributes gets the permissions the process umask allows
        Set<PosixFilePermission> defaultPermissions =
            Files.getPosixFilePermissions(Files.createFile(tempDir.resolve("reference")));
        Path filePath = tempDir.resolve("species_uniprot");

        EnsEMBLBioMartUtils.saveFile(filePath, Collections.singletonList("G1\tT1\tP1\tQ1"));

        assertThat(Files.getPosixFilePermissions(filePath), is(equalTo(defaultPermissions)));
    }
}
