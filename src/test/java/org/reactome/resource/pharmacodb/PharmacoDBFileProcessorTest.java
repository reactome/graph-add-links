package org.reactome.resource.pharmacodb;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

public class PharmacoDBFileProcessorTest {
    private static final String GTOPDB_VERSION_LINE = "\"# GtoPdb Version: 2026.4 - published: 2026-10-01\"\n";
    private static final String GTOPDB_HEADER = "\"Ligand id\",\"Name\",\"Chebi ID\",\"PubChem CID\"\n";

    // The leading columns of drugs_with_ids.csv, up to the last one read, as it is published now.
    private static final String PHARMACODB_HEADER =
        ",unique.drugid,smiles,inchikey,cid,FDA,PharmacoDB.uid,NSC_number,PharmacoDB.status\n";

    @TempDir
    Path tempDir;

    @Test
    public void linksLigandsToCompoundsWithTheSamePubChemCID() throws IOException {
        Map<String, Set<String>> result = process(
            GTOPDB_VERSION_LINE + GTOPDB_HEADER +
                ligand("1", "176871") +
                ligand("4", "999"),
            PHARMACODB_HEADER +
                compound("Erlotinib", "176871", "PDBC00001", "Present") +
                compound("Absent drug", "999", "PDBC00004", "Absent")
        );

        Map<String, Set<String>> expected = new HashMap<>();
        expected.put("1", set("PDBC00001"));
        assertEquals(expected, result);
    }

    @Test
    public void ligandsWithoutACIDAreNotLinkedToCompoundsWithoutACID() throws IOException {
        Map<String, Set<String>> result = process(
            GTOPDB_VERSION_LINE + GTOPDB_HEADER +
                ligand("1", "176871") +
                ligand("2", "") +
                ligand("3", "NA") +
                ligand("5", " "),
            PHARMACODB_HEADER +
                compound("Erlotinib", "176871", "PDBC00001", "Present") +
                compound("No CID empty", "", "PDBC00009", "Present") +
                compound("No CID NA", "NA", "PDBC00010", "Present") +
                compound("No CID blank", " ", "PDBC00011", "Present")
        );

        Map<String, Set<String>> expected = new HashMap<>();
        expected.put("1", set("PDBC00001"));
        assertEquals(expected, result);
    }

    @Test
    public void aCIDSharedByTwoCompoundsLinksTheLigandToBoth() throws IOException {
        Map<String, Set<String>> result = process(
            GTOPDB_VERSION_LINE + GTOPDB_HEADER +
                ligand("1", "176871"),
            PHARMACODB_HEADER +
                compound("Erlotinib", "176871", "PDBC00001", "Present") +
                compound("Erlotinib HCl", "176871", "PDBC00002", "Present")
        );

        Map<String, Set<String>> expected = new HashMap<>();
        expected.put("1", set("PDBC00001", "PDBC00002"));
        assertEquals(expected, result);
    }

    @Test
    public void readsAGtoPdbFileWithoutAVersionLine() throws IOException {
        Map<String, Set<String>> result = process(
            GTOPDB_HEADER +
                ligand("1", "176871"),
            PHARMACODB_HEADER +
                compound("Erlotinib", "176871", "PDBC00001", "Present")
        );

        Map<String, Set<String>> expected = new HashMap<>();
        expected.put("1", set("PDBC00001"));
        assertEquals(expected, result);
    }

    private Map<String, Set<String>> process(String gtoPdbContent, String pharmacoDBContent) throws IOException {
        Path gtoPdbFile = tempDir.resolve("gtp-ligands.csv");
        Path pharmacoDBFile = tempDir.resolve("pharmacodb_drugs_with_ids.csv");
        Files.write(gtoPdbFile, gtoPdbContent.getBytes(StandardCharsets.UTF_8));
        Files.write(pharmacoDBFile, pharmacoDBContent.getBytes(StandardCharsets.UTF_8));

        return new PharmacoDBFileProcessor(gtoPdbFile, pharmacoDBFile).getSourceToResourceIdentifiers();
    }

    private static String ligand(String ligandId, String pubChemId) {
        return "\"" + ligandId + "\",\"ligand " + ligandId + "\",\"\",\"" + pubChemId + "\"\n";
    }

    private static String compound(String name, String pubChemId, String pharmacoDBId, String status) {
        return "1," + name + ",C,KEY," + pubChemId + ",TRUE," + pharmacoDBId + ",123," + status + "\n";
    }

    private static Set<String> set(String... values) {
        return new HashSet<>(Arrays.asList(values));
    }
}
