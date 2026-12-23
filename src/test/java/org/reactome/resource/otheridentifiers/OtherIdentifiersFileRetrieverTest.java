package org.reactome.resource.otheridentifiers;

import org.junit.jupiter.api.Test;
import org.reactome.DownloadInfo;
import org.reactome.retrievers.Retriever;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * OtherIdentifiersFileRetriever downloads the other identifier files even when the UniProt files fail, then reports
 * the failure. No BioMart query is made: both parts are stand-ins.
 */
public class OtherIdentifiersFileRetrieverTest {

    private final List<String> downloadedParts = new ArrayList<>();

    @Test
    public void otherIdentifierFilesAreDownloadedWhenUniProtFilesFail() {
        // A non-200 BioMart answer is a RuntimeException, not an IOException
        OtherIdentifiersFileRetriever retriever = new OtherIdentifiersFileRetriever(
            new DownloadInfo("OtherIdentifiers"),
            getPart("uniprot", new RuntimeException("Unable to connect to url (HTTP 500)")),
            getPart("other identifiers", null)
        );

        IOException e = assertThrows(IOException.class, retriever::downloadFiles);

        assertTrue(e.getMessage().contains("UniProt"), e.getMessage());
        assertTrue(e.getMessage().contains("HTTP 500"), e.getMessage());
        assertEquals(Arrays.asList("uniprot", "other identifiers"), this.downloadedParts);
    }

    @Test
    public void bothPartsSucceeding() throws IOException {
        new OtherIdentifiersFileRetriever(
            new DownloadInfo("OtherIdentifiers"), getPart("uniprot", null), getPart("other identifiers", null)
        ).downloadFiles();

        assertEquals(Arrays.asList("uniprot", "other identifiers"), this.downloadedParts);
    }

    private Retriever getPart(String name, RuntimeException failure) {
        return new Retriever() {
            @Override
            public void downloadFiles() {
                downloadedParts.add(name);
                if (failure != null) {
                    throw failure;
                }
            }

            @Override
            public DownloadInfo getDownloadInfo() {
                return null;
            }
        };
    }
}
