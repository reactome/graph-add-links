package org.reactome.retrievers;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.reactome.DownloadInfo;
import org.reactome.otheridentifiers.retrievers.EnsEMBLBioMartUniProtRetriever;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * MultipleFileEnsEMBLBioMartUniProtRetriever tries every species even when one fails, then reports the failure.
 * BioMart is not queried: queryBioMart is overridden with canned rows.
 */
public class MultipleFileEnsEMBLBioMartUniProtRetrieverTest {

    @TempDir
    Path downloadDirectory;

    @Test
    public void everySpeciesIsTriedWhenOneFails() throws IOException {
        MultipleFileEnsEMBLBioMartUniProtRetriever multipleFileRetriever =
            new MultipleFileEnsEMBLBioMartUniProtRetriever(new DownloadInfo("OtherIdentifiers"), Arrays.asList(
                getRetriever("btaurus", false), getRetriever("celegans", true), getRetriever("drerio", false)
            ));

        IOException e = assertThrows(IOException.class, multipleFileRetriever::downloadFiles);

        assertTrue(e.getMessage().contains("1 of 3"), e.getMessage());
        assertTrue(e.getMessage().contains("biomart/celegans_uniprot"), e.getMessage());
        assertEquals(1, e.getSuppressed().length);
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

    private EnsEMBLBioMartUniProtRetriever getRetriever(String species, boolean queriesFail) {
        DownloadInfo.Downloadable downloadable = TestDownloadables.createBioMart(
            "OtherIdentifiers", species, Collections.singletonList("uniprotswissprot"),
            "biomart/" + species + "_uniprot", this.downloadDirectory
        );
        return new EnsEMBLBioMartUniProtRetriever(downloadable) {
            @Override
            protected List<String> queryBioMart(String bioMartSpeciesName, String searchTerm) throws IOException {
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
