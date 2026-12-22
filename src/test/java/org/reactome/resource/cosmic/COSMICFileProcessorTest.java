package org.reactome.resource.cosmic;

import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;
import java.util.stream.Stream;
import java.util.zip.GZIPOutputStream;

import static org.junit.jupiter.api.Assertions.*;

public class COSMICFileProcessorTest {

    private static final String HEADER = "COSMIC_GENE_ID\tLEGACY_GENE_ID\tGENE_SYMBOL\tGENE_ACCESSION\tENTREZ_ID\t" +
        "HGNC_ID\tIN_CANCER_CENSUS\tIS_EXPERT_CURATED";

    private Path tempDir;

    @BeforeEach
    public void createTempDir() throws IOException {
        tempDir = Files.createTempDirectory("cosmic-test");
    }

    @AfterEach
    public void deleteTempDir() throws IOException {
        try (Stream<Path> paths = Files.walk(tempDir)) {
            paths.sorted(Comparator.reverseOrder()).forEach(path -> path.toFile().delete());
        }
    }

    @Test
    public void geneSymbolsAreReadFromTsvInsideTarArchive() throws IOException {
        // Mirrors Cosmic_Genes_Tsv_v105_GRCh38.tar: a README followed by the gzipped TSV
        Path archive = writeArchive(
            HEADER,
            "COSG59238\tCOSG409406\tRBM4\tENSG00000173933.19\t5936\t9901\tn\tn",
            "COSG59239\tCOSG401900\tAL139039.1\tENSG00000216359.1\t\t\tn\tn",
            "COSG59240\tCOSG1\tTP53\tENSG00000141510.18\t7157\t11998\ty\ty"
        );

        Set<String> geneNames = new COSMICFileProcessor(archive).getCosmicGeneNames();

        assertEquals(new HashSet<>(Arrays.asList("RBM4", "AL139039.1", "TP53")), geneNames);
    }

    @Test
    public void geneSymbolColumnIsFoundByHeaderName() throws IOException {
        Path archive = writeArchive(
            "GENE_SYMBOL\tCOSMIC_GENE_ID",
            "BRCA1\tCOSG1"
        );

        assertEquals(Collections.singleton("BRCA1"), new COSMICFileProcessor(archive).getCosmicGeneNames());
    }

    @Test
    public void missingGeneSymbolColumnFails() throws IOException {
        Path archive = writeArchive(
            "Gene name\tAccession Number",
            "BRCA1\tENST00000357654"
        );

        IllegalStateException e = assertThrows(IllegalStateException.class,
            () -> new COSMICFileProcessor(archive).getCosmicGeneNames());
        assertTrue(e.getMessage().contains("GENE_SYMBOL"), e.getMessage());
        assertTrue(e.getMessage().contains("Gene name"), "the message shows the header: " + e.getMessage());
    }

    @Test
    public void refusesAFileWithAHeaderAndNoRows() throws IOException {
        Path archive = writeArchive(HEADER);

        IllegalStateException e = assertThrows(IllegalStateException.class,
            () -> new COSMICFileProcessor(archive).getCosmicGeneNames());
        assertTrue(e.getMessage().contains("no gene symbols"), e.getMessage());
    }

    @Test
    public void refusesAFileWhoseGeneSymbolsAreAllBlank() throws IOException {
        Path archive = writeArchive(
            HEADER,
            "COSG59238\tCOSG409406\t\tENSG00000173933.19\t5936\t9901\tn\tn",
            "COSG59239\tCOSG401900\t \tENSG00000216359.1\t\t\tn\tn",
            // A truncated row that stops before the GENE_SYMBOL column
            "COSG59240\tCOSG1"
        );

        assertThrows(IllegalStateException.class, () -> new COSMICFileProcessor(archive).getCosmicGeneNames());
    }

    @Test
    public void refusesAnEmptyFile() throws IOException {
        Path archive = writeArchiveWithTsv(new byte[0]);

        IllegalStateException e = assertThrows(IllegalStateException.class,
            () -> new COSMICFileProcessor(archive).getCosmicGeneNames());
        assertTrue(e.getMessage().contains("is empty"), e.getMessage());
    }

    @Test
    public void mapsUniProtAccessionsToTheGeneNamesCosmicHas() {
        Map<String, List<String>> uniProtToGeneNames = new HashMap<>();
        uniProtToGeneNames.put("P04637", Arrays.asList("TP53"));
        // Gene names from every ReferenceGeneProduct of the accession; only COSMIC's are kept
        uniProtToGeneNames.put("P38398", Arrays.asList("BRCA1", "RNF53"));
        uniProtToGeneNames.put("Q9NZQ7", Arrays.asList("CD274", "PDCD1LG1"));

        Map<String, Set<String>> result = new COSMICFileProcessor(Paths.get("Cosmic_Genes_Tsv_GRCh38.tar"))
            .mapUniProtIdentifiersToCosmicGeneNames(uniProtToGeneNames, set("TP53", "BRCA1", "KRAS"));

        assertEquals(set("TP53"), result.get("P04637"));
        assertEquals(set("BRCA1"), result.get("P38398"));
        assertFalse(result.containsKey("Q9NZQ7"), "an accession with no COSMIC gene gets no entry: " + result);
        assertEquals(2, result.size());
    }

    @Test
    public void refusesAFileThatMapsNothing() {
        Map<String, List<String>> uniProtToGeneNames = new HashMap<>();
        uniProtToGeneNames.put("P04637", Arrays.asList("TP53"));
        COSMICFileProcessor processor = new COSMICFileProcessor(Paths.get("Cosmic_Genes_Tsv_GRCh38.tar"));

        assertThrows(IllegalStateException.class,
            () -> processor.mapUniProtIdentifiersToCosmicGeneNames(uniProtToGeneNames, set("KRAS")));
    }

    @Test
    public void refusesWhenThereAreNoHumanReferenceGeneProducts() {
        COSMICFileProcessor processor = new COSMICFileProcessor(Paths.get("Cosmic_Genes_Tsv_GRCh38.tar"));

        assertThrows(IllegalStateException.class,
            () -> processor.mapUniProtIdentifiersToCosmicGeneNames(Collections.emptyMap(), set("TP53")));
    }

    @Test
    public void archiveWithoutTsvFails() throws IOException {
        Path archive = tempDir.resolve("empty.tar");
        try (TarArchiveOutputStream tar = new TarArchiveOutputStream(Files.newOutputStream(archive))) {
            addEntry(tar, "README_Cosmic_Genes_v105_GRCh38.txt", "COSMIC Genes".getBytes(StandardCharsets.UTF_8));
        }

        COSMICFileProcessor processor = new COSMICFileProcessor(archive);
        assertThrows(IllegalStateException.class, processor::getCosmicGeneNames);
    }

    private Path writeArchive(String... lines) throws IOException {
        return writeArchiveWithTsv((String.join("\n", lines) + "\n").getBytes(StandardCharsets.ISO_8859_1));
    }

    private Path writeArchiveWithTsv(byte[] tsv) throws IOException {
        ByteArrayOutputStream gzippedTsv = new ByteArrayOutputStream();
        try (OutputStream gzip = new GZIPOutputStream(gzippedTsv)) {
            gzip.write(tsv);
        }

        Path archive = tempDir.resolve("Cosmic_Genes_Tsv_v105_GRCh38.tar");
        try (TarArchiveOutputStream tar = new TarArchiveOutputStream(Files.newOutputStream(archive))) {
            addEntry(tar, "README_Cosmic_Genes_v105_GRCh38.txt", "COSMIC Genes".getBytes(StandardCharsets.UTF_8));
            addEntry(tar, "Cosmic_Genes_v105_GRCh38.tsv.gz", gzippedTsv.toByteArray());
        }
        return archive;
    }

    private static Set<String> set(String... values) {
        return new HashSet<>(Arrays.asList(values));
    }

    private static void addEntry(TarArchiveOutputStream tar, String name, byte[] content) throws IOException {
        TarArchiveEntry entry = new TarArchiveEntry(name);
        entry.setSize(content.length);
        tar.putArchiveEntry(entry);
        tar.write(content);
        tar.closeArchiveEntry();
    }
}
