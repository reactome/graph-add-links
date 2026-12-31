package org.reactome.otheridentifiers.retrievers;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.reactome.DownloadInfo;
import org.reactome.retrievers.TestDownloadables;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * EnsEMBLBioMartUniProtRetriever saves the rows of every search term in one file, and leaves the existing file
 * untouched when any query fails. BioMart is not queried: queryBioMart is overridden with canned rows.
 */
public class EnsEMBLBioMartUniProtRetrieverTest {

    private static final String SPECIES = "hsapiens";
    private static final String LOCAL_FILE_NAME = "biomart/hsapiens_uniprot";

    @TempDir
    Path downloadDirectory;

    @Test
    public void savesTheRowsOfEverySearchTermInOneFile() throws IOException {
        Map<String, List<String>> rowsBySearchTerm = new LinkedHashMap<>();
        rowsBySearchTerm.put("uniprotswissprot", Arrays.asList(
            "ENSG1\tENST1\tENSP1\tP00001",
            "ENSG2\tENST2\tENSP2\tP00002"
        ));
        rowsBySearchTerm.put("uniprotsptrembl", Collections.singletonList("ENSG3\tENST3\tENSP3\tA0A001"));
        List<String> queriedSearchTerms = new ArrayList<>();

        getRetriever(rowsBySearchTerm, queriedSearchTerms).downloadFile();

        assertEquals(Arrays.asList("uniprotswissprot", "uniprotsptrembl"), queriedSearchTerms);
        assertEquals(
            Arrays.asList("ENSG1\tENST1\tENSP1\tP00001", "ENSG2\tENST2\tENSP2\tP00002", "ENSG3\tENST3\tENSP3\tA0A001"),
            Files.readAllLines(getLocalFilePath())
        );
    }

    @Test
    public void failedQueryLeavesTheExistingFileUntouched() throws IOException {
        Files.createDirectories(getLocalFilePath().getParent());
        Files.write(getLocalFilePath(), Collections.singletonList("ENSG0\tENST0\tENSP0\tP00000"));
        Map<String, List<String>> rowsBySearchTerm = new LinkedHashMap<>();
        rowsBySearchTerm.put("uniprotswissprot", Collections.singletonList("ENSG1\tENST1\tENSP1\tP00001"));
        // No rows for uniprotsptrembl: its query fails

        assertThrows(IOException.class, () -> getRetriever(rowsBySearchTerm, new ArrayList<>()).downloadFile());

        assertEquals(Collections.singletonList("ENSG0\tENST0\tENSP0\tP00000"), Files.readAllLines(getLocalFilePath()));
        try (Stream<Path> files = Files.list(getLocalFilePath().getParent())) {
            List<Path> temporaryFiles = files.filter(path -> path.toString().endsWith(".part"))
                .collect(Collectors.toList());
            assertTrue(temporaryFiles.isEmpty(), temporaryFiles.toString());
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "ENSG1\tENST1\tENSP1\tP00001\t",
        "ENSG1\tENST1\tENSP1\tP00001\textra",
        "ENSG1\tENST1\tENSP1\t ",
        "   \tENST1\tENSP1\tP00001",
        "ENSG1\t   \tENSP1\tP00001",
        "ENSG1\tENST1\t   \tP00001",
        "\tENST1\tENSP1\tP00001",
        "ENSG1\t\tENSP1\tP00001",
        "ENSG1\tENST1\t\tP00001",
        "ENSG1\tENST1\tP00001"
    })
    public void invalidRowLeavesTheExistingFileUntouched(String invalidRow) throws IOException {
        Files.createDirectories(getLocalFilePath().getParent());
        Files.write(getLocalFilePath(), Collections.singletonList("ENSG0\tENST0\tENSP0\tP00000"));
        Map<String, List<String>> rowsBySearchTerm = new LinkedHashMap<>();
        rowsBySearchTerm.put("uniprotswissprot", Collections.singletonList(invalidRow));
        rowsBySearchTerm.put("uniprotsptrembl", Collections.singletonList("ENSG2\tENST2\tENSP2\tP00002"));

        IOException e = assertThrows(IOException.class,
            () -> getRetriever(rowsBySearchTerm, new ArrayList<>()).downloadFile());

        assertTrue(e.getMessage().contains("uniprotswissprot"), e.getMessage());
        assertEquals(Collections.singletonList("ENSG0\tENST0\tENSP0\tP00000"), Files.readAllLines(getLocalFilePath()));
        try (Stream<Path> files = Files.list(getLocalFilePath().getParent())) {
            List<Path> temporaryFiles = files.filter(path -> path.toString().endsWith(".part"))
                .collect(Collectors.toList());
            assertTrue(temporaryFiles.isEmpty(), temporaryFiles.toString());
        }
    }

    @Test
    public void malformedSecondQueryLeavesTheExistingFileUntouched() throws IOException {
        Files.createDirectories(getLocalFilePath().getParent());
        Files.write(getLocalFilePath(), Collections.singletonList("ENSG0\tENST0\tENSP0\tP00000"));
        Map<String, List<String>> rowsBySearchTerm = new LinkedHashMap<>();
        rowsBySearchTerm.put("uniprotswissprot", Collections.singletonList("ENSG1\tENST1\tENSP1\tP00001"));
        rowsBySearchTerm.put("uniprotsptrembl", Collections.singletonList("ENSG2\tENST2\tENSP2\tP00002\t"));
        List<String> queriedSearchTerms = new ArrayList<>();

        IOException e = assertThrows(IOException.class,
            () -> getRetriever(rowsBySearchTerm, queriedSearchTerms).downloadFile());

        assertEquals(Arrays.asList("uniprotswissprot", "uniprotsptrembl"), queriedSearchTerms);
        assertTrue(e.getMessage().contains("uniprotsptrembl"), e.getMessage());
        assertEquals(Collections.singletonList("ENSG0\tENST0\tENSP0\tP00000"), Files.readAllLines(getLocalFilePath()));
        try (Stream<Path> files = Files.list(getLocalFilePath().getParent())) {
            List<Path> temporaryFiles = files.filter(path -> path.toString().endsWith(".part"))
                .collect(Collectors.toList());
            assertTrue(temporaryFiles.isEmpty(), temporaryFiles.toString());
        }
    }

    private EnsEMBLBioMartUniProtRetriever getRetriever(
        Map<String, List<String>> rowsBySearchTerm, List<String> queriedSearchTerms) {

        DownloadInfo.Downloadable downloadable = TestDownloadables.createBioMart(
            "OtherIdentifiers", SPECIES, Arrays.asList("uniprotswissprot", "uniprotsptrembl"),
            LOCAL_FILE_NAME, this.downloadDirectory
        );
        return new EnsEMBLBioMartUniProtRetriever(downloadable) {
            @Override
            protected List<String> queryBioMart(String bioMartSpeciesName, String searchTerm) throws IOException {
                assertEquals(SPECIES, bioMartSpeciesName);
                queriedSearchTerms.add(searchTerm);
                if (!rowsBySearchTerm.containsKey(searchTerm)) {
                    throw new IOException("EnsEMBL BioMart query " + searchTerm + " failed");
                }
                return rowsBySearchTerm.get(searchTerm);
            }
        };
    }

    private Path getLocalFilePath() {
        return this.downloadDirectory.resolve(LOCAL_FILE_NAME);
    }
}
