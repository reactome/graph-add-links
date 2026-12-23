package org.reactome.retrievers;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.reactome.DownloadInfo;
import org.reactome.otheridentifiers.retrievers.EnsEMBLBioMartUniProtRetriever;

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
 * MultipleFileEnsEMBLBioMartUniProtRetriever downloads a species' file again only when it is not fresh, and tries
 * every species even when one fails, then reports the failure.
 * BioMart is not queried: queryBioMart is overridden with canned rows.
 */
public class MultipleFileEnsEMBLBioMartUniProtRetrieverTest {

    private static final String PREVIOUS_ROW = "ENSG0\tENST0\tENSP0\tOLD";

    @TempDir
    Path downloadDirectory;

    private final List<String> queriedSpecies = new ArrayList<>();

    @Test
    public void everySpeciesIsTriedWhenOneFails() throws IOException {
        MultipleFileEnsEMBLBioMartUniProtRetriever multipleFileRetriever =
            new MultipleFileEnsEMBLBioMartUniProtRetriever(new DownloadInfo("OtherIdentifiers"), Arrays.asList(
                getRetriever("btaurus", false), getRetriever("celegans", true), getRetriever("drerio", false)
            ));

        IOException e = assertThrows(IOException.class, multipleFileRetriever::downloadFiles);

        assertTrue(e.getMessage().contains("1 of 3"), e.getMessage());
        assertTrue(e.getMessage().contains("biomart/celegans_uniprot"), e.getMessage());
        assertTrue(e.getCause().getMessage().contains("celegans"), e.getCause().getMessage());
        assertTrue(Files.exists(getLocalFilePath("btaurus")));
        assertFalse(Files.exists(getLocalFilePath("celegans")));
        assertTrue(Files.exists(getLocalFilePath("drerio")), "the species after the failed one is still downloaded");
    }

    @Test
    public void noFailureThrowsNothing() throws IOException {
        new MultipleFileEnsEMBLBioMartUniProtRetriever(new DownloadInfo("OtherIdentifiers"), Arrays.asList(
            getRetriever("btaurus", false), getRetriever("drerio", false)
        )).downloadFiles();

        assertTrue(Files.exists(getLocalFilePath("btaurus")));
        assertTrue(Files.exists(getLocalFilePath("drerio")));
    }

    @Test
    public void freshFileIsNotDownloadedAgain() throws IOException {
        Files.createDirectories(getLocalFilePath("btaurus").getParent());
        Files.write(getLocalFilePath("btaurus"), Collections.singletonList(PREVIOUS_ROW));

        new MultipleFileEnsEMBLBioMartUniProtRetriever(new DownloadInfo("OtherIdentifiers"),
            Collections.singletonList(getRetriever("btaurus", false))).downloadFiles();

        assertTrue(this.queriedSpecies.isEmpty(), this.queriedSpecies.toString());
        assertEquals(Collections.singletonList(PREVIOUS_ROW), Files.readAllLines(getLocalFilePath("btaurus")));
    }

    @Test
    public void oldFileIsReplaced() throws IOException {
        Files.createDirectories(getLocalFilePath("btaurus").getParent());
        Files.write(getLocalFilePath("btaurus"), Collections.singletonList(PREVIOUS_ROW));
        Files.setLastModifiedTime(getLocalFilePath("btaurus"),
            FileTime.from(Instant.now().minus(3, ChronoUnit.DAYS)));

        new MultipleFileEnsEMBLBioMartUniProtRetriever(new DownloadInfo("OtherIdentifiers"),
            Collections.singletonList(getRetriever("btaurus", false))).downloadFiles();

        assertEquals(Collections.singletonList("btaurus"), this.queriedSpecies);
        assertEquals(Collections.singletonList("ENSG\tENST\tENSP\tbtaurus_P00001"),
            Files.readAllLines(getLocalFilePath("btaurus")));
    }

    private EnsEMBLBioMartUniProtRetriever getRetriever(String species, boolean queriesFail) {
        DownloadInfo.Downloadable downloadable = TestDownloadables.createBioMart(
            "OtherIdentifiers", species, Collections.singletonList("uniprotswissprot"),
            "biomart/" + species + "_uniprot", this.downloadDirectory
        );
        return new EnsEMBLBioMartUniProtRetriever(downloadable) {
            @Override
            protected List<String> queryBioMart(String bioMartSpeciesName, String searchTerm) throws IOException {
                queriedSpecies.add(bioMartSpeciesName);
                if (queriesFail) {
                    throw new IOException("EnsEMBL BioMart query " + bioMartSpeciesName + " failed");
                }
                return Collections.singletonList("ENSG\tENST\tENSP\t" + bioMartSpeciesName + "_P00001");
            }
        };
    }

    private Path getLocalFilePath(String species) {
        return this.downloadDirectory.resolve("biomart/" + species + "_uniprot");
    }
}
