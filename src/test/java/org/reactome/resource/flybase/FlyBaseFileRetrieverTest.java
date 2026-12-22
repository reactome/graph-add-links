package org.reactome.resource.flybase;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

public class FlyBaseFileRetrieverTest {
    private static final String CURRENT_BASE_URL =
        "https://s3ftp.flybase.org/releases/current/precomputed_files/genes/";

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
