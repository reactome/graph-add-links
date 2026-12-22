package org.reactome.resource.cosmic;

import org.junit.jupiter.api.Test;
import org.reactome.DownloadInfo;

import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

public class COSMICFileRetrieverTest {

    // The COSMIC "fileName" pattern from identifier-resources.json, so editing it there is tested here
    private static final Pattern GENES_FILE_PATTERN =
        Pattern.compile(new DownloadInfo("COSMIC").getDownloadables().get(0).getRemoteFileName());

    @Test
    public void highestReleaseIsChosen() {
        // Mirrors the escaped JSON the COSMIC download page embeds; releases are not listed in order
        String html = fileEntry("grch38/cosmic/v104/Cosmic_Genes_Tsv_v104_GRCh38.tar") +
            fileEntry("grch38/cosmic/v105/Cosmic_Genes_Tsv_v105_GRCh38.tar") +
            fileEntry("grch38/cosmic/v102/Cosmic_Genes_Tsv_v102_GRCh38.tar");

        assertEquals("grch38/cosmic/v105/Cosmic_Genes_Tsv_v105_GRCh38.tar",
            COSMICFileRetriever.getLatestRemoteFilePath(html, GENES_FILE_PATTERN));
    }

    @Test
    public void releasesAreComparedNumerically() {
        String html = fileEntry("grch38/cosmic/v99/Cosmic_Genes_Tsv_v99_GRCh38.tar") +
            fileEntry("grch38/cosmic/v100/Cosmic_Genes_Tsv_v100_GRCh38.tar");

        assertEquals("grch38/cosmic/v100/Cosmic_Genes_Tsv_v100_GRCh38.tar",
            COSMICFileRetriever.getLatestRemoteFilePath(html, GENES_FILE_PATTERN));
    }

    @Test
    public void otherFilesAndAssembliesAreIgnored() {
        String html = fileEntry("grch38/cosmic/v105/Cosmic_Genes_Tsv_v105_GRCh38.tar") +
            fileEntry("grch37/cosmic/v106/Cosmic_Genes_Tsv_v106_GRCh37.tar") +
            fileEntry("grch38/cosmic/v106/Cosmic_Genes_Fasta_v106_GRCh38.tar") +
            fileEntry("grch38/cosmic/v106/Cosmic_GenomeScreensMutant_Tsv_v106_GRCh38.tar") +
            // Release in the directory and the file name disagree
            fileEntry("grch38/cosmic/v107/Cosmic_Genes_Tsv_v105_GRCh38.tar");

        assertEquals("grch38/cosmic/v105/Cosmic_Genes_Tsv_v105_GRCh38.tar",
            COSMICFileRetriever.getLatestRemoteFilePath(html, GENES_FILE_PATTERN));
    }

    @Test
    public void longerPathsAreNotMatched() {
        String html = fileEntry("grch38/cosmic/v105/Cosmic_Genes_Tsv_v105_GRCh38.tar") +
            // A newer release's checksum or recompressed copy, or the same path under another directory
            fileEntry("grch38/cosmic/v106/Cosmic_Genes_Tsv_v106_GRCh38.tar.md5") +
            fileEntry("grch38/cosmic/v107/Cosmic_Genes_Tsv_v107_GRCh38.tar.gz") +
            fileEntry("archive/grch38/cosmic/v108/Cosmic_Genes_Tsv_v108_GRCh38.tar") +
            fileEntry("old_grch38/cosmic/v109/Cosmic_Genes_Tsv_v109_GRCh38.tar") +
            fileEntry("grch38/cosmic/v110/Cosmic_Genes_Tsv_v110_GRCh38.tar/README");

        assertEquals("grch38/cosmic/v105/Cosmic_Genes_Tsv_v105_GRCh38.tar",
            COSMICFileRetriever.getLatestRemoteFilePath(html, GENES_FILE_PATTERN));
    }

    @Test
    public void signedDownloadURLIsReadFromTheEndpointReply() {
        assertEquals("https://example.org/Cosmic_Genes_Tsv_v105_GRCh38.tar?X-Amz-Signature=abc&X-Amz-Expires=3600",
            COSMICFileRetriever.getSignedDownloadURL(
                "{\"url\": \"https://example.org/Cosmic_Genes_Tsv_v105_GRCh38.tar?X-Amz-Signature=abc&X-Amz-Expires=3600\"}"
            ).toString());
    }

    @Test
    public void endpointReplyWithoutAURLIsRefused() {
        IllegalStateException e = assertThrows(IllegalStateException.class,
            () -> COSMICFileRetriever.getSignedDownloadURL("{\"error\": \"https://example.org/?X-Amz-Signature=abc\"}"));
        assertFalse(e.getMessage().contains("X-Amz-Signature"), "the reply is not echoed: " + e.getMessage());
    }

    @Test
    public void invalidURLInTheEndpointReplyIsRefusedWithoutEchoingIt() {
        IllegalStateException e = assertThrows(IllegalStateException.class,
            () -> COSMICFileRetriever.getSignedDownloadURL("{\"url\": \"not a url ?X-Amz-Signature=abc\"}"));
        assertFalse(e.getMessage().contains("X-Amz-Signature"), "the url value is not echoed: " + e.getMessage());

        IllegalStateException relative = assertThrows(IllegalStateException.class,
            () -> COSMICFileRetriever.getSignedDownloadURL("{\"url\": \"/downloads/x.tar?X-Amz-Signature=abc\"}"));
        assertFalse(relative.getMessage().contains("X-Amz-Signature"), relative.getMessage());
    }

    @Test
    public void nonHttpsURLInTheEndpointReplyIsRefused() {
        assertThrows(IllegalStateException.class,
            () -> COSMICFileRetriever.getSignedDownloadURL("{\"url\": \"http://example.org/x.tar\"}"));
        assertThrows(IllegalStateException.class,
            () -> COSMICFileRetriever.getSignedDownloadURL("{\"url\": \"file:///etc/passwd\"}"));
    }

    @Test
    public void endpointReplyThatIsNotJSONIsRefused() {
        assertThrows(IllegalStateException.class,
            () -> COSMICFileRetriever.getSignedDownloadURL("<html><body>Please log in</body></html>"));
    }

    @Test
    public void noMatchingFileFails() {
        String html = fileEntry("grch37/cosmic/v105/Cosmic_Genes_Tsv_v105_GRCh37.tar");

        assertThrows(IllegalStateException.class,
            () -> COSMICFileRetriever.getLatestRemoteFilePath(html, GENES_FILE_PATTERN));
    }

    private static String fileEntry(String s3Object) {
        return "{\\\"s3_object\\\":\\\"" + s3Object + "\\\",\\\"s3_bucket\\\":\\\"cosmic-downloads-production\\\"},";
    }
}
