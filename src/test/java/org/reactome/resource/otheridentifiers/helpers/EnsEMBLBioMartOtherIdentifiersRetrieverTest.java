package org.reactome.resource.otheridentifiers.helpers;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.reactome.DownloadInfo;
import org.reactome.retrievers.TestDownloadables;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * EnsEMBLBioMartOtherIdentifiersRetriever saves the rows of every microarray platform and search term in the
 * configured local file, and MultipleFileEnsEMBLBioMartOtherIdentifierRetriever downloads it again only when it is
 * not fresh. BioMart is not queried: the microarray list and queryBioMart are overridden with canned answers.
 */
public class EnsEMBLBioMartOtherIdentifiersRetrieverTest {

    private static final String SPECIES = "hsapiens";
    private static final List<String> MICROARRAY_TYPES = Arrays.asList("affy_hg_u133a", "illumina_humanht_12_v4");
    private static final List<String> SEARCH_TERMS = Arrays.asList("go_id", "entrezgene_id");
    private static final String PREVIOUS_ROW = "ENSG0\tENST0\tENSP0\tOLD";

    @TempDir
    Path downloadDirectory;

    private final List<String> queriedSearchTerms = new ArrayList<>();

    @Test
    public void filePathIsTheConfiguredLocalFile() {
        // downloadFileIfNeeded checks the configured local file for freshness, so the file must be saved there
        assertEquals(getLocalFilePath(), getRetriever().getFilePath());
    }

    @Test
    public void savesTheRowsOfEveryMicroarrayAndSearchTermInOneFile() throws IOException {
        getRetriever().downloadFile();

        List<String> expectedSearchTerms = new ArrayList<>(MICROARRAY_TYPES);
        expectedSearchTerms.addAll(SEARCH_TERMS);
        assertEquals(expectedSearchTerms, this.queriedSearchTerms);

        List<String> expectedRows = new ArrayList<>();
        for (String searchTerm : expectedSearchTerms) {
            expectedRows.add(rowFor(searchTerm));
        }
        assertEquals(expectedRows, Files.readAllLines(getLocalFilePath()));
    }

    @Test
    public void failedLaterTermLeavesTheExistingFileUntouched() throws IOException {
        // The first microarray term returns rows, a later one fails: nothing may be saved
        writePreviousFile(Instant.now().minus(3, ChronoUnit.DAYS));
        String failingSearchTerm = MICROARRAY_TYPES.get(1);
        EnsEMBLBioMartOtherIdentifiersRetriever retriever = new EnsEMBLBioMartOtherIdentifiersRetriever(
            TestDownloadables.createBioMart(
                "OtherIdentifiers", SPECIES, SEARCH_TERMS, getLocalFileName(SPECIES), this.downloadDirectory
            )) {
            @Override
            protected List<String> getMicroarrayTypesBySpecies() {
                return MICROARRAY_TYPES;
            }

            @Override
            protected List<String> queryBioMart(String bioMartSpeciesName, String searchTerm) throws IOException {
                queriedSearchTerms.add(searchTerm);
                if (searchTerm.equals(failingSearchTerm)) {
                    throw new IOException("EnsEMBL BioMart query " + searchTerm + " failed: Query ERROR");
                }
                return Collections.singletonList(rowFor(searchTerm));
            }
        };

        assertThrows(IOException.class, retriever::downloadFile);

        assertEquals(Arrays.asList(MICROARRAY_TYPES.get(0), failingSearchTerm), this.queriedSearchTerms);
        assertEquals(Collections.singletonList(PREVIOUS_ROW), Files.readAllLines(getLocalFilePath()));
        try (Stream<Path> files = Files.list(getLocalFilePath().getParent())) {
            List<Path> temporaryFiles = files.filter(path -> path.toString().endsWith(".part"))
                .collect(Collectors.toList());
            assertTrue(temporaryFiles.isEmpty(), temporaryFiles.toString());
        }
    }

    @Test
    public void freshFileIsNotDownloadedAgain() throws IOException {
        writePreviousFile(Instant.now());

        getMultipleFileRetriever().downloadFiles();

        assertTrue(this.queriedSearchTerms.isEmpty(), this.queriedSearchTerms.toString());
        assertEquals(Collections.singletonList(PREVIOUS_ROW), Files.readAllLines(getLocalFilePath()));
    }

    @Test
    public void oldFileIsReplaced() throws IOException {
        writePreviousFile(Instant.now().minus(3, ChronoUnit.DAYS));

        getMultipleFileRetriever().downloadFiles();

        assertFalse(this.queriedSearchTerms.isEmpty());
        List<String> savedRows = Files.readAllLines(getLocalFilePath());
        assertFalse(savedRows.contains(PREVIOUS_ROW), savedRows.toString());
        assertEquals(MICROARRAY_TYPES.size() + SEARCH_TERMS.size(), savedRows.size());
    }

    @Test
    public void everySpeciesIsTriedWhenOneFails() throws IOException {
        // As when BioMart has no rows with an identifier for one species, or its query fails
        MultipleFileEnsEMBLBioMartOtherIdentifierRetriever multipleFileRetriever =
            new MultipleFileEnsEMBLBioMartOtherIdentifierRetriever(new DownloadInfo("OtherIdentifiers"), Arrays.asList(
                getRetriever("btaurus", false), getRetriever("celegans", true), getRetriever("drerio", false)
            ));

        IOException e = assertThrows(IOException.class, multipleFileRetriever::downloadFiles);

        assertTrue(e.getMessage().contains("1 of 3"), e.getMessage());
        assertTrue(e.getMessage().contains("celegans_microarray_go_ncbi_ids"), e.getMessage());
        assertTrue(Files.exists(getLocalFilePath("btaurus")));
        assertFalse(Files.exists(getLocalFilePath("celegans")));
        assertTrue(Files.exists(getLocalFilePath("drerio")), "the species after the failed one is still downloaded");
    }

    private void writePreviousFile(Instant lastModified) throws IOException {
        Files.createDirectories(getLocalFilePath().getParent());
        Files.write(getLocalFilePath(), Collections.singletonList(PREVIOUS_ROW));
        Files.setLastModifiedTime(getLocalFilePath(), FileTime.from(lastModified));
    }

    private MultipleFileEnsEMBLBioMartOtherIdentifierRetriever getMultipleFileRetriever() {
        return new MultipleFileEnsEMBLBioMartOtherIdentifierRetriever(
            new DownloadInfo("OtherIdentifiers"), Collections.singletonList(getRetriever())
        );
    }

    private EnsEMBLBioMartOtherIdentifiersRetriever getRetriever() {
        return getRetriever(SPECIES, false);
    }

    private EnsEMBLBioMartOtherIdentifiersRetriever getRetriever(String species, boolean queriesFail) {
        DownloadInfo.Downloadable downloadable = TestDownloadables.createBioMart(
            "OtherIdentifiers", species, SEARCH_TERMS, getLocalFileName(species), this.downloadDirectory
        );
        return new EnsEMBLBioMartOtherIdentifiersRetriever(downloadable) {
            @Override
            protected List<String> getMicroarrayTypesBySpecies() {
                return MICROARRAY_TYPES;
            }

            @Override
            protected List<String> queryBioMart(String bioMartSpeciesName, String searchTerm) throws IOException {
                assertEquals(species, bioMartSpeciesName);
                queriedSearchTerms.add(searchTerm);
                if (queriesFail) {
                    throw new IOException("EnsEMBL BioMart query " + species + "/" + searchTerm + " failed");
                }
                return Collections.singletonList(rowFor(searchTerm));
            }
        };
    }

    private static String rowFor(String searchTerm) {
        return "ENSG\tENST\tENSP\t" + searchTerm + "_identifier";
    }

    private Path getLocalFilePath() {
        return getLocalFilePath(SPECIES);
    }

    private Path getLocalFilePath(String species) {
        return this.downloadDirectory.resolve(getLocalFileName(species));
    }

    private static String getLocalFileName(String species) {
        return "biomart/" + species + "_microarray_go_ncbi_ids";
    }
}
