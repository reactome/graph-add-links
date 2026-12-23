package org.reactome.resource.otheridentifiers;

import org.junit.jupiter.api.Test;
import org.reactome.DownloadInfo;
import org.reactome.retrievers.DownloadFailures;
import org.reactome.retrievers.Retriever;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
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
    public void otherIdentifierFilesAreNotTriedWhenTheServiceIsUnavailable() {
        // The UniProt files stopped early because BioMart looked unavailable: the other identifier files would only
        // time out too
        OtherIdentifiersFileRetriever retriever = new OtherIdentifiersFileRetriever(
            new DownloadInfo("OtherIdentifiers"),
            getPart("uniprot", new DownloadFailures.ServiceUnavailableException("1 of 1 downloads failed")),
            getPart("other identifiers", null)
        );

        assertThrows(DownloadFailures.ServiceUnavailableException.class, retriever::downloadFiles);
        assertEquals(Collections.singletonList("uniprot"), this.downloadedParts);
    }

    @Test
    public void bothPartsSucceeding() throws IOException {
        new OtherIdentifiersFileRetriever(
            new DownloadInfo("OtherIdentifiers"), getPart("uniprot", null), getPart("other identifiers", null)
        ).downloadFiles();

        assertEquals(Arrays.asList("uniprot", "other identifiers"), this.downloadedParts);
    }

    private Retriever getPart(String name, Exception failure) {
        return new Retriever() {
            @Override
            public void downloadFiles() throws IOException {
                downloadedParts.add(name);
                if (failure instanceof IOException) {
                    throw (IOException) failure;
                }
                if (failure != null) {
                    throw (RuntimeException) failure;
                }
            }

            @Override
            public DownloadInfo getDownloadInfo() {
                return null;
            }
        };
    }
}
