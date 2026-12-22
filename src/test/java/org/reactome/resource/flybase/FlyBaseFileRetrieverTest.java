package org.reactome.resource.flybase;

import org.junit.jupiter.api.Test;

import java.net.MalformedURLException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

public class FlyBaseFileRetrieverTest {
    private static final String CURRENT_BASE_URL =
        "https://s3ftp.flybase.org/releases/current/precomputed_files/genes/";
    // As configured in identifier-resources.json
    private static final String FILE_NAME_PATTERN = "fbgn_NAseq_Uniprot_fb_\\d{4}_\\d{2}.tsv.gz";

    @Test
    public void remoteFileURLIsTheListedFileUnderItsReleaseDirectory() throws MalformedURLException {
        String listingHTML = String.join(System.lineSeparator(),
            "<html><body><ul>",
            "<li><a href=\"fbgn_fbtr_fbpp_fb_2026_03.tsv.gz\">fbgn_fbtr_fbpp_fb_2026_03.tsv.gz</a></li>",
            "<li><a href=\"fbgn_NAseq_Uniprot_fb_2026_03.tsv.gz\">fbgn_NAseq_Uniprot_fb_2026_03.tsv.gz</a></li>",
            "</ul></body></html>"
        );

        assertEquals(
            "https://s3ftp.flybase.org/releases/FB2026_03/precomputed_files/genes/fbgn_NAseq_Uniprot_fb_2026_03.tsv.gz",
            FlyBaseFileRetriever.getRemoteFileURL(CURRENT_BASE_URL, FILE_NAME_PATTERN, listingHTML).toString()
        );
    }

    @Test
    public void listingWithoutAMatchingFileIsRefused() {
        String listingHTML = "<html><body><a href=\"fbgn_fbtr_fbpp_fb_2026_03.tsv.gz\">x</a></body></html>";

        assertThrows(IllegalStateException.class,
            () -> FlyBaseFileRetriever.getRemoteFileURL(CURRENT_BASE_URL, FILE_NAME_PATTERN, listingHTML));
    }

    @Test
    public void currentDirectoryIsReplacedWithReleaseDirectoryFromFileName() {
        assertEquals(
            "https://s3ftp.flybase.org/releases/FB2026_03/precomputed_files/genes/",
            FlyBaseFileRetriever.getReleaseBaseURL(CURRENT_BASE_URL, "fbgn_NAseq_Uniprot_fb_2026_03.tsv.gz")
        );
    }

    @Test
    public void baseURLIsUnchangedWhenFileNameHasNoReleaseVersion() {
        assertEquals(
            CURRENT_BASE_URL,
            FlyBaseFileRetriever.getReleaseBaseURL(CURRENT_BASE_URL, "fbgn_NAseq_Uniprot.tsv.gz")
        );
    }

    @Test
    public void baseURLIsUnchangedWhenItDoesNotPointAtCurrent() {
        String releaseBaseURL = "https://s3ftp.flybase.org/releases/FB2026_02/precomputed_files/genes/";
        assertEquals(
            releaseBaseURL,
            FlyBaseFileRetriever.getReleaseBaseURL(releaseBaseURL, "fbgn_NAseq_Uniprot_fb_2026_03.tsv.gz")
        );
    }
}
