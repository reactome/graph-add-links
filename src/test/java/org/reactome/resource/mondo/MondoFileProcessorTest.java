package org.reactome.resource.mondo;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

public class MondoFileProcessorTest {

    private static final String HEADER =
        "format-version: 1.2\n" +
        "data-version: releases/2026-12-01\n" +
        "ontology: mondo\n";

    private Path tempDir;

    @BeforeEach
    public void createTempDir() throws IOException {
        tempDir = Files.createTempDirectory("mondo-test");
    }

    @AfterEach
    public void deleteTempDir() throws IOException {
        try (Stream<Path> paths = Files.walk(tempDir)) {
            paths.sorted(Comparator.reverseOrder()).forEach(path -> path.toFile().delete());
        }
    }

    @Test
    public void mapsEachEquivalentDiseaseOntologyIdToTheMondoId() throws IOException {
        Path file = write(
            term("MONDO:0000001", "disease",
                "xref: DOID:4 {source=\"MONDO:equivalentTo\", source=\"EFO:0000408\"}",
                "xref: NCIT:C2991 {source=\"MONDO:equivalentTo\", source=\"DOID:4\"}"),
            term("MONDO:0005015", "diabetes mellitus",
                "xref: DOID:9351 {source=\"MONDO:equivalentTo\"}")
        );

        Map<String, Set<String>> result = processor(file).getSourceToResourceIdentifiers();

        assertEquals(set("0000001"), result.get("DOID:4"));
        assertEquals(set("0005015"), result.get("DOID:9351"));
        assertEquals(set("DOID:4", "DOID:9351"), result.keySet(),
            "only DOID cross-references are keys, not other ones whose qualifier names a DOID");
    }

    @Test
    public void aTypedefAfterTheLastTermDoesNotTakeOverThatTerm() throws IOException {
        Path file = write(
            term("MONDO:0000002", "a disease", "xref: DOID:162 {source=\"MONDO:equivalentTo\"}"),
            "[Typedef]\n" +
            "id: RO:0002573\n" +
            "name: has modifier\n" +
            "xref: DOID:999 {source=\"MONDO:equivalentTo\"}\n"
        );

        Map<String, Set<String>> result = processor(file).getSourceToResourceIdentifiers();

        assertEquals(set("0000002"), result.get("DOID:162"));
        assertEquals(set("DOID:162"), result.keySet(), "the Typedef's lines are skipped");
    }

    @Test
    public void aBlockOtherThanTermBetweenTermsBelongsToNoTerm() throws IOException {
        Path file = write(
            term("MONDO:0000003", "first", "xref: DOID:1 {source=\"MONDO:equivalentTo\"}"),
            "[Instance]\n" +
            "id: MONDO:9999999\n" +
            "name: an instance\n" +
            "xref: DOID:2 {source=\"MONDO:equivalentTo\"}\n",
            term("MONDO:0000004", "second", "xref: DOID:3 {source=\"MONDO:equivalentTo\"}")
        );

        Map<String, Set<String>> result = processor(file).getSourceToResourceIdentifiers();

        assertEquals(set("0000003"), result.get("DOID:1"));
        assertEquals(set("0000004"), result.get("DOID:3"));
        assertEquals(set("DOID:1", "DOID:3"), result.keySet());
    }

    @Test
    public void skipsObsoleteTerms() throws IOException {
        Path file = write(
            term("MONDO:0000005", "obsolete disease",
                "is_obsolete: true",
                "xref: DOID:5 {source=\"MONDO:obsoleteEquivalent\"}",
                "xref: DOID:6 {source=\"MONDO:equivalentTo\"}"),
            term("MONDO:0000006", "current disease", "xref: DOID:7 {source=\"MONDO:equivalentTo\"}")
        );

        Map<String, Set<String>> result = processor(file).getSourceToResourceIdentifiers();

        assertEquals(set("DOID:7"), result.keySet());
    }

    @Test
    public void keepsOnlyCrossReferencesQualifiedAsEquivalent() throws IOException {
        Path file = write(
            term("MONDO:0000007", "a disease",
                "xref: DOID:10 {source=\"MONDO:equivalentTo\", source=\"MONDO:obsolete\"}",
                "xref: DOID:11 {source=\"MONDO:equivalentObsolete\"}",
                "xref: DOID:12 {source=\"MONDO:relatedTo\"}",
                "xref: DOID:13 {source=\"EFO:0000408\"}",
                "xref: DOID:14")
        );

        Map<String, Set<String>> result = processor(file).getSourceToResourceIdentifiers();

        assertEquals(set("DOID:10", "DOID:11"), result.keySet());
    }

    @Test
    public void skipsTermsImportedFromOtherOntologies() throws IOException {
        Path file = write(
            term("CHEBI:36683", "organochlorine compound", "xref: DOID:20 {source=\"MONDO:equivalentTo\"}"),
            term("http://identifiers.org/ncbigene/804486", "CYTB", "xref: DOID:21 {source=\"MONDO:equivalentTo\"}"),
            term("MONDO:0000008", "a disease", "xref: DOID:22 {source=\"MONDO:equivalentTo\"}")
        );

        Map<String, Set<String>> result = processor(file).getSourceToResourceIdentifiers();

        assertEquals(set("DOID:22"), result.keySet());
    }

    @Test
    public void mapsADiseaseOntologyIdToEveryEquivalentMondoTerm() throws IOException {
        Path file = write(
            term("MONDO:0000009", "one", "xref: DOID:30 {source=\"MONDO:equivalentTo\"}"),
            term("MONDO:0000010", "two", "xref: DOID:30 {source=\"MONDO:equivalentTo\"}")
        );

        Map<String, Set<String>> result = processor(file).getSourceToResourceIdentifiers();

        assertEquals(set("0000009", "0000010"), result.get("DOID:30"));
    }

    @Test
    public void aBlockHeaderWithACommentStillEndsTheCurrentTerm() throws IOException {
        Path file = write(
            term("MONDO:0000011", "first", "xref: DOID:40 {source=\"MONDO:equivalentTo\"}"),
            "[Term] ! a comment\n" +
            "id: MONDO:0000012\n" +
            "name: second\n" +
            "xref: DOID:41 {source=\"MONDO:equivalentTo\"}\n",
            "[Typedef] ! a relation\n" +
            "id: RO:0002573\n" +
            "name: has modifier\n"
        );

        Map<String, Set<String>> result = processor(file).getSourceToResourceIdentifiers();

        assertEquals(set("0000011"), result.get("DOID:40"));
        assertEquals(set("0000012"), result.get("DOID:41"));
        assertEquals(set("DOID:40", "DOID:41"), result.keySet());
    }

    @Test
    public void ignoresCommentsAndModifiersOnIdAndObsoleteLines() throws IOException {
        Path file = write(
            "[Term]\n" +
            "id: MONDO:0000013 ! a disease\n" +
            "name: a disease\n" +
            "xref: DOID:50 {source=\"MONDO:equivalentTo\"} ! a comment\n",
            "[Term]\n" +
            "id: MONDO:0000014\n" +
            "name: obsolete, with a comment\n" +
            "is_obsolete: true ! a comment\n" +
            "xref: DOID:51 {source=\"MONDO:equivalentTo\"}\n",
            "[Term]\n" +
            "id: MONDO:0000015\n" +
            "name: obsolete, with a modifier\n" +
            "is_obsolete: true {source=\"x\"}\n" +
            "xref: DOID:52 {source=\"MONDO:equivalentTo\"}\n"
        );

        Map<String, Set<String>> result = processor(file).getSourceToResourceIdentifiers();

        assertEquals(set("0000013"), result.get("DOID:50"));
        assertEquals(set("DOID:50"), result.keySet());
    }

    @Test
    public void skipsATermWithMoreThanOneIdOrAMalformedId() throws IOException {
        Path file = write(
            "[Term]\n" +
            "id: MONDO:0000016\n" +
            "id: MONDO:0000017\n" +
            "name: two ids\n" +
            "xref: DOID:60 {source=\"MONDO:equivalentTo\"}\n",
            term("MONDO:00018", "short id", "xref: DOID:61 {source=\"MONDO:equivalentTo\"}"),
            term("MONDO:0000019", "fine", "xref: DOID:62 {source=\"MONDO:equivalentTo\"}")
        );

        Map<String, Set<String>> result = processor(file).getSourceToResourceIdentifiers();

        assertEquals(set("DOID:62"), result.keySet());
    }

    @Test
    public void readsTheQualifierAfterADescriptionAndWithSpaces() throws IOException {
        Path file = write(
            term("MONDO:0000020", "a disease",
                "xref: DOID:70 \"a {braced \\\" description\" {source=\"MONDO:equivalentTo\"}",
                "xref: DOID:71 \"{source=\\\"MONDO:equivalentTo\\\"}\" {source=\"EFO:1\"}",
                "xref: DOID:72 {source = \"MONDO:equivalentTo\"}",
                "xref: DOID:73 {source=\"MONDO:obsoleteEquivalentObsolete\"}")
        );

        Map<String, Set<String>> result = processor(file).getSourceToResourceIdentifiers();

        assertEquals(set("DOID:70", "DOID:72"), result.keySet());
    }

    @Test
    public void aBraceInsideADescriptionIsNotTheQualifier() throws IOException {
        Path file = write(
            term("MONDO:0000022", "a disease",
                // Malformed descriptions holding a qualifier-like decoy: neither may be read as one.
                "xref: DOID:90 \"{source=\"MONDO:equivalentTo\"}\" {source=\"EFO:1\"}",
                "xref: DOID:91 \"a \\\" {source=\"MONDO:equivalentTo\"} b\" {source=\"EFO:1\"}"),
            control()
        );

        Map<String, Set<String>> result = processor(file).getSourceToResourceIdentifiers();

        assertEquals(set(CONTROL_DOID), result.keySet());
    }

    @Test
    public void aBraceInsideACommentIsNotTheQualifier() throws IOException {
        Path file = write(
            term("MONDO:0000023", "a disease",
                "xref: DOID:92 ! a comment {source=\"MONDO:equivalentTo\"}",
                "xref: DOID:93 \"a description\" ! a comment {source=\"MONDO:equivalentTo\"}",
                "xref: DOID:94 \"a description\" {source=\"MONDO:equivalentTo\"} ! a comment")
        );

        Map<String, Set<String>> result = processor(file).getSourceToResourceIdentifiers();

        assertEquals(set("DOID:94"), result.keySet());
    }

    @Test
    public void onlyASourceModifierNamesTheSource() throws IOException {
        Path file = write(
            term("MONDO:0000024", "a disease",
                "xref: DOID:95 {not_source=\"MONDO:equivalentTo\"}",
                "xref: DOID:96 {x:source=\"MONDO:equivalentTo\"}",
                "xref: DOID:97 {other=\"x\", source=\"MONDO:equivalentTo\"}")
        );

        Map<String, Set<String>> result = processor(file).getSourceToResourceIdentifiers();

        assertEquals(set("DOID:97"), result.keySet());
    }

    @Test
    public void aLaterIsObsoleteFalseDoesNotRevive() throws IOException {
        Path file = write(
            term("MONDO:0000025", "a disease",
                "is_obsolete: true",
                "is_obsolete: false",
                "xref: DOID:98 {source=\"MONDO:equivalentTo\"}"),
            control()
        );

        Map<String, Set<String>> result = processor(file).getSourceToResourceIdentifiers();

        assertEquals(set(CONTROL_DOID), result.keySet());
    }

    @Test
    public void aQualifierCutOffBeforeItsClosingBraceNamesNoSource() throws IOException {
        Path file = write(
            term("MONDO:0000026", "a disease", "xref: DOID:99 {source=\"MONDO:equivalentTo\""),
            control()
        );

        Map<String, Set<String>> result = processor(file).getSourceToResourceIdentifiers();

        assertEquals(set(CONTROL_DOID), result.keySet());
    }

    @Test
    public void refusesAnEmptyFile() throws IOException {
        assertRefused(writeRaw(""), "format-version");
    }

    @Test
    public void refusesAnHtmlPage() throws IOException {
        assertRefused(writeRaw(
            "<!DOCTYPE html>\n<html><head><title>503 Service Unavailable</title></head>\n" +
            "<body>[Term] id: MONDO:0000001</body></html>\n"), "format-version");
    }

    @Test
    public void refusesAnotherOntology() throws IOException {
        assertRefused(writeRaw(
            "format-version: 1.2\nontology: doid\n\n" +
            term("MONDO:0000001", "a disease", "xref: DOID:4 {source=\"MONDO:equivalentTo\"}")),
            "ontology: mondo");
    }

    @Test
    public void refusesAFileWhoseHeaderComesAfterABlock() throws IOException {
        assertRefused(writeRaw(
            term("MONDO:0000001", "a disease", "xref: DOID:4 {source=\"MONDO:equivalentTo\"}") +
            "\n" + HEADER), "format-version");
    }

    @Test
    public void refusesAFileWithNoTerms() throws IOException {
        assertRefused(write(), "no current MONDO term");
    }

    @Test
    public void refusesAFileCutOffAfterItsHeader() throws IOException {
        assertRefused(writeRaw(HEADER), "no current MONDO term");
    }

    @Test
    public void refusesAFileWithTermsButNoLinks() throws IOException {
        assertRefused(write(term("MONDO:0000027", "a disease", "xref: NCIT:C2991 {source=\"MONDO:equivalentTo\"}")),
            "No Disease Ontology identifier");
    }

    @Test
    public void refusesAFileCutOffAmongItsTerms() throws IOException {
        String terms = term("MONDO:0000028", "a disease", "xref: DOID:4 {source=\"MONDO:equivalentTo\"}") + "\n" +
            term("MONDO:0000029", "cut off", "xref: DOID:5 {source=\"MONDO:equivalentTo\"}");
        assertRefused(writeRaw(HEADER + "\n" + terms), "cut off");
        assertRefused(writeRaw(HEADER + "\n" + terms + "\n[Typedef]\n" + terms), "cut off");
    }

    @Test
    public void refusesAFileCutOffInsideABlockHeader() throws IOException {
        String terms = term("MONDO:0000030", "a disease", "xref: DOID:4 {source=\"MONDO:equivalentTo\"}");
        for (String cut : Arrays.asList("[", "[T", "[Ter", "[Term", "[Typedef")) {
            assertRefused(writeRaw(HEADER + "\n" + terms + "\n" + cut), "no closing ']'");
        }
    }

    @Test
    public void refusesAMalformedBlockHeaderInsideTheFile() throws IOException {
        assertRefused(write(control(), "[Term\nid: MONDO:0000032\nname: malformed\n"), "no closing ']'");
    }

    @Test
    public void anUnknownBlockAfterTheLastTermDoesNotShowTheFileIsWhole() throws IOException {
        String terms = term("MONDO:0000031", "a disease", "xref: DOID:4 {source=\"MONDO:equivalentTo\"}");
        assertRefused(writeRaw(HEADER + "\n" + terms + "\n[Foo]\nid: x\n"), "cut off");
    }

    @Test
    public void anInstanceAfterTheLastTermShowsTheFileIsWhole() throws IOException {
        Path file = writeRaw(HEADER + "\n" + control() + "\n[Instance]\nid: x\n");

        Map<String, Set<String>> result = processor(file).getSourceToResourceIdentifiers();

        assertEquals(set(CONTROL_DOID), result.keySet());
    }

    @Test
    public void readsAFileCutOffAmongItsTypedefs() throws IOException {
        Path file = writeRaw(HEADER + "\n" + control() + "\n" + TYPEDEF + "\n[Typedef]\nid: BFO:00");

        Map<String, Set<String>> result = processor(file).getSourceToResourceIdentifiers();

        assertEquals(set(CONTROL_DOID), result.keySet());
    }

    @Test
    public void refusesAFileThatIsNotUtf8() throws IOException {
        Path file = tempDir.resolve("mondo.obo");
        Files.write(file, (HEADER + "\n" + control() + "\n" + TYPEDEF).getBytes(StandardCharsets.UTF_16));
        assertRefused(file, "not UTF-8");
    }

    @Test
    public void refusesAnOntologyWhoseIdOnlyStartsWithMondo() throws IOException {
        assertRefused(writeRaw("format-version: 1.2\nontology: mondo-base\n\n" + control() + "\n" + TYPEDEF),
            "ontology: mondo");
    }

    @Test
    public void refusesAHeaderWithoutFormatVersion() throws IOException {
        assertRefused(writeRaw("ontology: mondo\n\n" + control() + "\n" + TYPEDEF), "format-version");
    }

    @Test
    public void readsAFileStartingWithAByteOrderMark() throws IOException {
        Path file = writeRaw("\uFEFF" + HEADER + "\n" + control() + "\n" + TYPEDEF);

        Map<String, Set<String>> result = processor(file).getSourceToResourceIdentifiers();

        assertEquals(set(CONTROL_DOID), result.keySet());
    }

    @Test
    public void readsWindowsLineEndings() throws IOException {
        Path file = write(term("MONDO:0000021", "a disease", "xref: DOID:80 {source=\"MONDO:equivalentTo\"}")
            .replace("\n", "\r\n"));

        Map<String, Set<String>> result = processor(file).getSourceToResourceIdentifiers();

        assertEquals(set("0000021"), result.get("DOID:80"));
    }

    private static final String TYPEDEF = "[Typedef]\nid: BFO:0000050\nname: part of\n";

    private static final String CONTROL_DOID = "DOID:1000";

    /**
     * @return A term that maps, so a fixture whose other terms map nothing is not refused as empty
     */
    private static String control() {
        return term("MONDO:0001000", "control", "xref: " + CONTROL_DOID + " {source=\"MONDO:equivalentTo\"}");
    }

    private static void assertRefused(Path file, String messagePart) {
        IllegalStateException e = assertThrows(IllegalStateException.class,
            () -> processor(file).getSourceToResourceIdentifiers());
        assertTrue(e.getMessage().contains(messagePart), e.getMessage());
        assertTrue(e.getMessage().contains(file.toString()), e.getMessage());
    }

    private Path writeRaw(String content) throws IOException {
        Path file = tempDir.resolve("mondo.obo");
        Files.write(file, content.getBytes(StandardCharsets.UTF_8));
        return file;
    }

    private static String term(String id, String name, String... lines) {
        StringBuilder block = new StringBuilder("[Term]\nid: " + id + "\nname: " + name + "\n");
        for (String line : lines) {
            block.append(line).append("\n");
        }
        return block.toString();
    }

    /**
     * @return A file with the header, the blocks and, as in mondo.obo, a [Typedef] after them all
     */
    private Path write(String... blocks) throws IOException {
        return writeRaw(HEADER + "\n" + String.join("\n", blocks) + "\n" + TYPEDEF);
    }

    private static MondoFileProcessor processor(Path file) {
        return new MondoFileProcessor(file);
    }

    private static Set<String> set(String... values) {
        return new TreeSet<>(Arrays.asList(values));
    }
}
