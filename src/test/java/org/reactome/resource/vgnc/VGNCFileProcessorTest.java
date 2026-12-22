package org.reactome.resource.vgnc;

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

public class VGNCFileProcessorTest {

    // The columns of all_vgnc_gene_set_All.tsv as VGNC publishes it now: uniprot_ids is
    // the 22nd column (index 21), and pubmed_id follows it.
    private static final List<String> CURRENT_COLUMNS = Arrays.asList(
        "taxon_id", "vgnc_id", "symbol", "name", "locus_group", "locus_type", "status", "location",
        "location_sortable", "alias_symbol", "alias_name", "prev_symbol", "prev_name", "gene_group",
        "gene_group_id", "date_approved_reserved", "date_symbol_changed", "date_name_changed",
        "date_modified", "ncbi_id", "ensembl_gene_id", "uniprot_ids", "pubmed_id", "horde_id",
        "hgnc_orthologs"
    );

    private Path tempDir;

    @BeforeEach
    public void createTempDir() throws IOException {
        tempDir = Files.createTempDirectory("vgnc-test");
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
            row(CURRENT_COLUMNS, "VGNC:57950", "A0A2I3SRZ7|\"H2QCI3\"", "1234567"),
            row(CURRENT_COLUMNS, "VGNC:10495", "H2QG98", "2591067"),
            row(CURRENT_COLUMNS, "VGNC:14526", "", "")
        );

        Map<String, Set<String>> result = new VGNCFileProcessor(file).getSourceToResourceIdentifiers();

        assertEquals(set("57950"), result.get("A0A2I3SRZ7"));
        assertEquals(set("57950"), result.get("H2QCI3"));
        assertEquals(set("10495"), result.get("H2QG98"));
        assertEquals(3, result.size(), "only UniProt accessions are keys: " + result.keySet());
    }

    @Test
    public void followsTheColumnWhereverItMoves() throws IOException {
        List<String> moved = new ArrayList<>(CURRENT_COLUMNS);
        moved.remove("ncbi_id");
        moved.add(3, "ncbi_id");
        moved.remove("uniprot_ids");
        moved.add(2, "uniprot_ids");
        Path file = write(moved, row(moved, "VGNC:57950", "H2QCI3", "1234567"));

        assertEquals(set("57950"), new VGNCFileProcessor(file).getSourceToResourceIdentifiers().get("H2QCI3"));
    }

    @Test
    public void refusesAFileWithoutTheColumnsItNeeds() throws IOException {
        List<String> renamed = CURRENT_COLUMNS.stream()
            .map(c -> c.equals("uniprot_ids") ? "uniprot" : c)
            .collect(Collectors.toList());
        Path file = write(renamed, row(renamed, "VGNC:57950", "H2QCI3", "1234567"));

        IllegalStateException e = assertThrows(IllegalStateException.class,
            () -> new VGNCFileProcessor(file).getSourceToResourceIdentifiers());
        assertTrue(e.getMessage().contains("uniprot_ids"), e.getMessage());
    }

    @Test
    public void refusesAFileThatMapsNothing() throws IOException {
        Path file = write(CURRENT_COLUMNS, row(CURRENT_COLUMNS, "VGNC:14526", "", ""));

        assertThrows(IllegalStateException.class,
            () -> new VGNCFileProcessor(file).getSourceToResourceIdentifiers());
    }

    @Test
    public void refusesAnEmptyFile() throws IOException {
        Path file = Files.write(tempDir.resolve("all_vgnc_gene_set_All.tsv"), new byte[0]);

        assertThrows(IllegalStateException.class,
            () -> new VGNCFileProcessor(file).getSourceToResourceIdentifiers());
    }

    /** A row with the VGNC id, UniProt ids and PubMed id in their named columns, the rest filled. */
    private static String row(List<String> columns, String vgncId, String uniProtIds, String pubMedId) {
        return IntStream.range(0, columns.size()).mapToObj(i -> {
            switch (columns.get(i)) {
                case "vgnc_id": return vgncId;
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
        return Files.write(tempDir.resolve("all_vgnc_gene_set_All.tsv"), lines, StandardCharsets.ISO_8859_1);
    }

    private static Set<String> set(String... values) {
        return new HashSet<>(Arrays.asList(values));
    }
}
