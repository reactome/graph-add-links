package org.reactome.resource.hgnc;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

public class HGNCFileProcessorTest {

    // The leading columns of hgnc_complete_set.txt as HGNC publishes it now: uniprot_ids is
    // the 25th column (index 24), and pubmed_id follows it.
    private static final List<String> CURRENT_COLUMNS = Arrays.asList(
        "hgnc_id", "symbol", "name", "locus_group", "locus_type", "status", "location",
        "location_sortable", "alias_symbol", "alias_name", "prev_symbol", "prev_name", "gene_group",
        "gene_group_id", "date_approved_reserved", "date_symbol_changed", "date_name_changed",
        "date_modified", "entrez_id", "ensembl_gene_id", "vega_id", "ena", "refseq_accession",
        "ccds_id", "uniprot_ids", "pubmed_id", "mgd_id", "rgd_id"
    );

    private Path tempDir;

    @BeforeEach
    public void createTempDir() throws IOException {
        tempDir = Files.createTempDirectory("hgnc-test");
    }

    @AfterEach
    public void deleteTempDir() throws IOException {
        try (Stream<Path> paths = Files.walk(tempDir)) {
            paths.sorted(Comparator.reverseOrder()).forEach(path -> path.toFile().delete());
        }
    }

    @Test
    public void readsUniProtIdentifiersFromTheNamedColumn() throws IOException {
        Path file = write(CURRENT_COLUMNS,
            row(CURRENT_COLUMNS, "HGNC:11998", "P04637", "1234567"),
            row(CURRENT_COLUMNS, "HGNC:5", "P04217|\"Q68CK6\"", "2591067"),
            row(CURRENT_COLUMNS, "HGNC:37133", "", "")
        );

        Map<String, Set<String>> result = new HGNCFileProcessor(file).getSourceToResourceIdentifiers();

        assertEquals(set("11998"), result.get("P04637"));
        assertEquals(set("5"), result.get("P04217"));
        assertEquals(set("5"), result.get("Q68CK6"));
        assertEquals(3, result.size(), "only UniProt accessions are keys: " + result.keySet());
    }

    @Test
    public void followsTheColumnWhereverItMoves() throws IOException {
        List<String> moved = new ArrayList<>(CURRENT_COLUMNS);
        moved.remove("vega_id");
        moved.add(3, "vega_id");
        moved.remove("uniprot_ids");
        moved.add(2, "uniprot_ids");
        Path file = write(moved, row(moved, "HGNC:11998", "P04637", "1234567"));

        assertEquals(set("11998"), new HGNCFileProcessor(file).getSourceToResourceIdentifiers().get("P04637"));
    }

    @Test
    public void refusesAFileWithoutTheColumnsItNeeds() throws IOException {
        List<String> renamed = CURRENT_COLUMNS.stream()
            .map(c -> c.equals("uniprot_ids") ? "uniprot" : c)
            .collect(Collectors.toList());
        Path file = write(renamed, row(renamed, "HGNC:11998", "P04637", "1234567"));

        IllegalStateException e = assertThrows(IllegalStateException.class,
            () -> new HGNCFileProcessor(file).getSourceToResourceIdentifiers());
        assertTrue(e.getMessage().contains("uniprot_ids"), e.getMessage());
    }

    @Test
    public void refusesAFileThatMapsNothing() throws IOException {
        Path file = write(CURRENT_COLUMNS, row(CURRENT_COLUMNS, "HGNC:37133", "", ""));

        assertThrows(IllegalStateException.class,
            () -> new HGNCFileProcessor(file).getSourceToResourceIdentifiers());
    }

    /** A row with the HGNC id, UniProt ids and PubMed id in their named columns, the rest filled. */
    private static String row(List<String> columns, String hgncId, String uniProtIds, String pubMedId) {
        return IntStream.range(0, columns.size()).mapToObj(i -> {
            switch (columns.get(i)) {
                case "hgnc_id": return hgncId;
                case "uniprot_ids": return uniProtIds;
                case "pubmed_id": return pubMedId;
                default: return "x" + i;
            }
        }).collect(Collectors.joining("\t"));
    }

    private Path write(List<String> header, String... rows) throws IOException {
        List<String> lines = new ArrayList<>();
        lines.add(String.join("\t", header));
        lines.addAll(Arrays.asList(rows));
        return Files.write(tempDir.resolve("hgnc_complete_set.txt"), lines, StandardCharsets.ISO_8859_1);
    }

    private static Set<String> set(String... values) {
        return new HashSet<>(Arrays.asList(values));
    }
}
