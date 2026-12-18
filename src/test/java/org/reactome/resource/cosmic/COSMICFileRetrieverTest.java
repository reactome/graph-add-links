package org.reactome.resource.cosmic;

import org.junit.jupiter.api.Test;

import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

public class COSMICFileRetrieverTest {

    // Same pattern as the COSMIC "fileName" in identifier-resources.json
    private static final Pattern GENES_FILE_PATTERN =
        Pattern.compile("grch38/cosmic/v(\\d+)/Cosmic_Genes_Tsv_v\\1_GRCh38\\.tar");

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
    public void noMatchingFileFails() {
        String html = fileEntry("grch37/cosmic/v105/Cosmic_Genes_Tsv_v105_GRCh37.tar");

        assertThrows(IllegalStateException.class,
            () -> COSMICFileRetriever.getLatestRemoteFilePath(html, GENES_FILE_PATTERN));
    }

    private static String fileEntry(String s3Object) {
        return "{\\\"s3_object\\\":\\\"" + s3Object + "\\\",\\\"s3_bucket\\\":\\\"cosmic-downloads-production\\\"},";
    }
}
