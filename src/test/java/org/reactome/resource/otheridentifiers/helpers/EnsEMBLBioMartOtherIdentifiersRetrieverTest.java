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

import static org.junit.jupiter.api.Assertions.*;

/**
 * EnsEMBLBioMartOtherIdentifiersRetriever saves the rows of every microarray platform and search term in the
 * configured local file, and MultipleFileEnsEMBLBioMartOtherIdentifierRetriever downloads it again only when it is
 * not fresh. BioMart is not queried: the microarray list and queryBioMart are overridden with canned answers.
 */
public class EnsEMBLBioMartOtherIdentifiersRetrieverTest {

    private static final String SPECIES = "hsapiens";
    private static final String LOCAL_FILE_NAME = "biomart/hsapiens_microarray_go_ncbi_ids";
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
        DownloadInfo.Downloadable downloadable = TestDownloadables.createBioMart(
            "OtherIdentifiers", SPECIES, SEARCH_TERMS, LOCAL_FILE_NAME, this.downloadDirectory
        );
        return new EnsEMBLBioMartOtherIdentifiersRetriever(downloadable) {
            @Override
            protected List<String> getMicroarrayTypesBySpecies() {
                return MICROARRAY_TYPES;
            }

            @Override
            protected List<String> queryBioMart(String bioMartSpeciesName, String searchTerm) {
                assertEquals(SPECIES, bioMartSpeciesName);
                queriedSearchTerms.add(searchTerm);
                return Collections.singletonList(rowFor(searchTerm));
            }
        };
    }

    private static String rowFor(String searchTerm) {
        return "ENSG\tENST\tENSP\t" + searchTerm + "_identifier";
    }

    private Path getLocalFilePath() {
        return this.downloadDirectory.resolve(LOCAL_FILE_NAME);
    }
}
