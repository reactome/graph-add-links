package org.reactome.otheridentifiers;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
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

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * EnsEMBLBioMartFileWriter replaces the file rather than appending to it, so downloading again never duplicates rows,
 * and leaves the existing file and no temporary file behind when it does not save.
 */
public class EnsEMBLBioMartFileWriterTest {

    @TempDir
    Path tempDir;

    @Test
    public void savesTheRowsOfEveryWriteInOrder() throws IOException {
        Path filePath = tempDir.resolve("species_uniprot");

        try (EnsEMBLBioMartFileWriter fileWriter = new EnsEMBLBioMartFileWriter(filePath)) {
            fileWriter.writeRows(Arrays.asList("G1\tT1\tP1\tQ1", "G2\tT2\tP2\tQ2"));
            fileWriter.writeRows(Collections.emptyList());
            fileWriter.writeRows(Collections.singletonList("G3\tT3\tP3\tQ3"));
            fileWriter.save();
        }

        assertEquals(Arrays.asList("G1\tT1\tP1\tQ1", "G2\tT2\tP2\tQ2", "G3\tT3\tP3\tQ3"), Files.readAllLines(filePath));
        assertNoTemporaryFile(tempDir);
    }

    @Test
    public void replacesAnExistingFile() throws IOException {
        Path filePath = tempDir.resolve("species_uniprot");
        Files.write(filePath, Collections.singletonList("OLD\tOLD\tOLD\tOLD"));

        save(filePath, Arrays.asList("G1\tT1\tP1\tQ1", "G2\tT2\tP2\tQ2"));
        save(filePath, Arrays.asList("G1\tT1\tP1\tQ1", "G2\tT2\tP2\tQ2"));

        assertEquals(Arrays.asList("G1\tT1\tP1\tQ1", "G2\tT2\tP2\tQ2"), Files.readAllLines(filePath));
    }

    @Test
    public void createsMissingDirectoryAndLeavesNoTemporaryFile() throws IOException {
        Path filePath = tempDir.resolve("biomart").resolve("species_uniprot");

        save(filePath, Collections.singletonList("G1\tT1\tP1\tQ1"));

        assertNoTemporaryFile(filePath.getParent());
        assertEquals(Collections.singletonList("G1\tT1\tP1\tQ1"), Files.readAllLines(filePath));
    }

    @Test
    public void refusesAnEmptyResultAndKeepsTheExistingFile() throws IOException {
        Path filePath = tempDir.resolve("species_uniprot");
        Files.write(filePath, Collections.singletonList("G1\tT1\tP1\tQ1"));

        assertThrows(IOException.class, () -> save(filePath, Collections.emptyList()));

        assertEquals(Collections.singletonList("G1\tT1\tP1\tQ1"), Files.readAllLines(filePath));
        assertNoTemporaryFile(tempDir);
    }

    @Test
    public void closingWithoutSavingKeepsTheExistingFileAndRemovesTheTemporaryFile() throws IOException {
        // As when a later search term's query fails after earlier terms' rows were written
        Path filePath = tempDir.resolve("species_uniprot");
        Files.write(filePath, Collections.singletonList("G0\tT0\tP0\tQ0"));

        try (EnsEMBLBioMartFileWriter fileWriter = new EnsEMBLBioMartFileWriter(filePath)) {
            fileWriter.writeRows(Collections.singletonList("G1\tT1\tP1\tQ1"));
        }

        assertEquals(Collections.singletonList("G0\tT0\tP0\tQ0"), Files.readAllLines(filePath));
        assertNoTemporaryFile(tempDir);
    }

    @Test
    public void failedMoveRemovesTheTemporaryFile() throws IOException {
        // A non-empty directory where the file should be: the move into place fails
        Path filePath = tempDir.resolve("species_uniprot");
        Files.createDirectories(filePath);
        Files.write(filePath.resolve("blocking"), Collections.singletonList("x"));

        assertThrows(IOException.class, () -> save(filePath, Collections.singletonList("G1\tT1\tP1\tQ1")));

        assertNoTemporaryFile(tempDir);
    }

    @Test
    public void savedFileHasDefaultPermissions() throws IOException {
        assumeTrue(FileSystems.getDefault().supportedFileAttributeViews().contains("posix"));

        // A file created with no explicit attributes gets the permissions the process umask allows
        Set<PosixFilePermission> defaultPermissions =
            Files.getPosixFilePermissions(Files.createFile(tempDir.resolve("reference")));
        Path filePath = tempDir.resolve("species_uniprot");

        save(filePath, Collections.singletonList("G1\tT1\tP1\tQ1"));

        assertEquals(defaultPermissions, Files.getPosixFilePermissions(filePath));
    }

    private static void save(Path filePath, List<String> rows) throws IOException {
        try (EnsEMBLBioMartFileWriter fileWriter = new EnsEMBLBioMartFileWriter(filePath)) {
            fileWriter.writeRows(rows);
            fileWriter.save();
        }
    }

    static void assertNoTemporaryFile(Path directory) throws IOException {
        try (Stream<Path> files = Files.list(directory)) {
            List<Path> temporaryFiles = files.filter(path -> path.toString().endsWith(".part"))
                .collect(Collectors.toList());
            assertTrue(temporaryFiles.isEmpty(), temporaryFiles.toString());
        }
    }
}
