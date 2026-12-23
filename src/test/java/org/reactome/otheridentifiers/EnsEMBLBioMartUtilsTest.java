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

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * BioMart responses are refused when they report an error or are incomplete, and keep only lines with an
 * identifier. saveFile replaces the file rather than appending to it, so downloading again never duplicates rows.
 */
public class EnsEMBLBioMartUtilsTest {

    private static final String QUERY = "hsapiens_gene_ensembl/uniprotswissprot";

    @TempDir
    Path tempDir;

    @Test
    public void completedResponseReturnsRowsWithoutStamp() throws IOException {
        List<String> response = Arrays.asList(
            "ENSG00000139618\tENST00000380152\tENSP00000369497\tP51587",
            "ENSG00000141510\tENST00000269305\tENSP00000269305\tP04637",
            "[success]"
        );

        assertEquals(response.subList(0, 2), getCompletedQueryResults(response));
    }

    @Test
    public void completedResponseWithTrailingBlankLineIsAccepted() throws IOException {
        List<String> response = Arrays.asList(
            "ENSG00000139618\tENST00000380152\tENSP00000369497\tP51587",
            "[success]",
            ""
        );

        assertEquals(response.subList(0, 1), getCompletedQueryResults(response));
    }

    @Test
    public void completedEmptyResultIsAccepted() throws IOException {
        assertTrue(getCompletedQueryResults(Collections.singletonList("[success]")).isEmpty());
    }

    @Test
    public void completedResponseKeepsOnlyRowsWithAnIdentifier() throws IOException {
        List<String> response = Arrays.asList(
            "G1\tT1\tP1\tQ1",
            "G2\tT2\tP2\t",
            "G3\tT3\tP3",
            "G4\tT4\tP4\tQ4",
            "[success]"
        );

        assertEquals(Arrays.asList("G1\tT1\tP1\tQ1", "G4\tT4\tP4\tQ4"), getCompletedQueryResults(response));
    }

    @Test
    public void queryErrorIsRefused() {
        List<String> response = Collections.singletonList(
            "Query ERROR: caught BioMart::Exception::Usage: Dataset nosuchspecies_gene_ensembl NOT FOUND"
        );

        IOException e = assertThrows(IOException.class, () -> getCompletedQueryResults(response));
        assertTrue(e.getMessage().contains("NOT FOUND"), e.getMessage());
    }

    @Test
    public void queryErrorBeforeStampIsRefused() {
        List<String> response = Arrays.asList(
            "ENSG00000139618\tENST00000380152\tENSP00000369497\tP51587",
            "Query ERROR: caught BioMart::Exception: something went wrong",
            "[success]"
        );

        assertThrows(IOException.class, () -> getCompletedQueryResults(response));
    }

    @Test
    public void truncatedResponseIsRefused() {
        List<String> response = Arrays.asList(
            "ENSG00000139618\tENST00000380152\tENSP00000369497\tP51587",
            "ENSG00000141510\tENST00000269305\tENSP000002"
        );

        IOException e = assertThrows(IOException.class, () -> getCompletedQueryResults(response));
        assertTrue(e.getMessage().contains("incomplete"), e.getMessage());
    }

    @Test
    public void emptyResponseIsRefused() {
        assertThrows(IOException.class, () -> getCompletedQueryResults(Collections.emptyList()));
    }

    @Test
    public void replacesAnExistingFile() throws IOException {
        Path filePath = tempDir.resolve("species_uniprot");
        Files.write(filePath, Collections.singletonList("OLD\tOLD\tOLD\tOLD"));

        EnsEMBLBioMartUtils.saveFile(filePath, Arrays.asList("G1\tT1\tP1\tQ1", "G2\tT2\tP2\tQ2"));
        EnsEMBLBioMartUtils.saveFile(filePath, Arrays.asList("G1\tT1\tP1\tQ1", "G2\tT2\tP2\tQ2"));

        assertEquals(Arrays.asList("G1\tT1\tP1\tQ1", "G2\tT2\tP2\tQ2"), Files.readAllLines(filePath));
    }

    @Test
    public void createsMissingDirectoryAndLeavesNoTemporaryFile() throws IOException {
        Path filePath = tempDir.resolve("biomart").resolve("species_uniprot");

        EnsEMBLBioMartUtils.saveFile(filePath, Collections.singletonList("G1\tT1\tP1\tQ1"));

        try (Stream<Path> files = Files.list(filePath.getParent())) {
            List<Path> temporaryFiles = files.filter(path -> path.toString().endsWith(".part"))
                .collect(Collectors.toList());
            assertTrue(temporaryFiles.isEmpty(), temporaryFiles.toString());
        }
        assertEquals(Collections.singletonList("G1\tT1\tP1\tQ1"), Files.readAllLines(filePath));
    }

    @Test
    public void refusesAnEmptyResultAndKeepsTheExistingFile() throws IOException {
        Path filePath = tempDir.resolve("species_uniprot");
        Files.write(filePath, Collections.singletonList("G1\tT1\tP1\tQ1"));

        assertThrows(IOException.class, () -> EnsEMBLBioMartUtils.saveFile(filePath, Collections.emptyList()));

        assertEquals(Collections.singletonList("G1\tT1\tP1\tQ1"), Files.readAllLines(filePath));
    }

    @Test
    public void savedFileHasDefaultPermissions() throws IOException {
        assumeTrue(FileSystems.getDefault().supportedFileAttributeViews().contains("posix"));

        // A file created with no explicit attributes gets the permissions the process umask allows
        Set<PosixFilePermission> defaultPermissions =
            Files.getPosixFilePermissions(Files.createFile(tempDir.resolve("reference")));
        Path filePath = tempDir.resolve("species_uniprot");

        EnsEMBLBioMartUtils.saveFile(filePath, Collections.singletonList("G1\tT1\tP1\tQ1"));

        assertEquals(defaultPermissions, Files.getPosixFilePermissions(filePath));
    }

    private static List<String> getCompletedQueryResults(List<String> responseLines) throws IOException {
        BufferedReader response = new BufferedReader(new StringReader(String.join("\n", responseLines)));
        return EnsEMBLBioMartUtils.getCompletedQueryResults(response, QUERY);
    }
}
