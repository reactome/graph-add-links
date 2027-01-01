package org.reactome.resource.orphanet;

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
import static org.reactome.utils.ExternalEntityAssertions.SECRET;
import static org.reactome.utils.ExternalEntityAssertions.assertExternalEntityRefused;

public class OrphanetFileProcessorTest {

    private Path tempDir;

    @BeforeEach
    public void createTempDir() throws IOException {
        tempDir = Files.createTempDirectory("orphanet-test");
    }

    @AfterEach
    public void deleteTempDir() throws IOException {
        try (Stream<Path> paths = Files.walk(tempDir)) {
            paths.sorted(Comparator.reverseOrder()).forEach(path -> path.toFile().delete());
        }
    }

    @Test
    public void mapsEachReactomeUniProtReferenceToTheGeneSymbol() throws IOException {
        Path file = write(
            disorder(
                gene("AK9", ref("OMIM", "615358"), ref("SwissProt", "Q5TCS8"), ref("Reactome", "Q5TCS8")),
                gene("CHRND", ref("Reactome", "Q07001"))
            )
        );

        Map<String, Set<String>> result = processor(file).getSourceToResourceIdentifiers();

        assertEquals(set("AK9"), result.get("Q5TCS8"));
        assertEquals(set("CHRND"), result.get("Q07001"));
        assertEquals(set("Q5TCS8", "Q07001"), result.keySet(), "only Reactome references are keys");
    }

    @Test
    public void keepsEveryReactomeReferenceOfAGene() throws IOException {
        Path file = write(disorder(gene("TOR1AIP1", ref("Reactome", "Q5JTV8"), ref("Reactome", "Q5JTV8-2"))));

        Map<String, Set<String>> result = processor(file).getSourceToResourceIdentifiers();

        assertEquals(set("Q5JTV8", "Q5JTV8-2"), result.keySet());
    }

    @Test
    public void skipsReactomeStableIdentifiers() throws IOException {
        Path file = write(disorder(gene("AGA", ref("Reactome", "R-HSA-6788784"), ref("Reactome", "P20933"))));

        Map<String, Set<String>> result = processor(file).getSourceToResourceIdentifiers();

        assertEquals(set("P20933"), result.keySet());
    }

    @Test
    public void aGeneListedUnderSeveralDisordersIsMappedOnce() throws IOException {
        Path file = write(
            disorder(gene("CHRND", ref("Reactome", "Q07001"))),
            disorder(gene("CHRND", ref("Reactome", "Q07001")))
        );

        Map<String, Set<String>> result = processor(file).getSourceToResourceIdentifiers();

        assertEquals(Collections.singletonMap("Q07001", set("CHRND")), result);
    }

    @Test
    public void refusesAFileWithNoReactomeUniProtReference() throws IOException {
        Path file = write(disorder(gene("AK9", ref("SwissProt", "Q5TCS8"), ref("Reactome", "R-HSA-6788784"))));

        assertThrows(IllegalStateException.class,
            () -> processor(file).getSourceToResourceIdentifiers());
    }

    @Test
    public void refusesTheOldPartnerFileLayout() throws IOException {
        // The layout of BDD_partners/genes_diseases_external_references.xml, which Orphanet no longer serves.
        Path file = writeRaw(String.join("\n",
            "<?xml version=\"1.0\" encoding=\"UTF-8\"?>",
            "<JDBOR><GeneList><Gene id=\"1\"><Symbol>CHRND</Symbol>",
            "<ExternalReferenceList><ExternalReference id=\"2\"><Source>Reactome</Source>",
            "<Reference>Q07001</Reference></ExternalReference></ExternalReferenceList>",
            "</Gene></GeneList></JDBOR>"));

        assertThrows(IllegalStateException.class,
            () -> processor(file).getSourceToResourceIdentifiers());
    }

    @Test
    public void refusesAnHTMLErrorPage() throws IOException {
        Path file = writeRaw("<html><body><h1>404 Not Found</h1><p>The page<br>was not found</p></body></html>");

        assertThrows(RuntimeException.class,
            () -> processor(file).getSourceToResourceIdentifiers());
    }

    @Test
    public void trimsWhitespaceAroundTheGeneSymbol() throws IOException {
        Path file = write(disorder(gene("\n      CHRND  \n    ", ref("Reactome", "Q07001"))));

        assertEquals(set("CHRND"), processor(file).getSourceToResourceIdentifiers().get("Q07001"));
    }

    @Test
    public void acceptsAFileWithTheMinimumNumberOfPairs() throws IOException {
        Path file = write(disorder(genes(OrphanetFileProcessor.MINIMUM_PAIRS)));

        assertEquals(OrphanetFileProcessor.MINIMUM_PAIRS,
            new OrphanetFileProcessor(file).getSourceToResourceIdentifiers().size());
    }

    @Test
    public void refusesAFileWithFewerPairsThanTheMinimum() throws IOException {
        Path file = write(disorder(genes(OrphanetFileProcessor.MINIMUM_PAIRS - 1)));

        IllegalStateException e = assertThrows(IllegalStateException.class,
            () -> new OrphanetFileProcessor(file).getSourceToResourceIdentifiers());
        assertTrue(e.getMessage().contains(
            "Only " + (OrphanetFileProcessor.MINIMUM_PAIRS - 1) + " gene symbol to UniProt pair(s)"), e.getMessage());
    }

    @Test
    public void theMinimumCountsPairsNotUniProtIdentifiers() throws IOException {
        // One UniProt accession shared by two genes (as Q16637 is by SMN1 and SMN2): the minimum number of pairs,
        // over one UniProt identifier fewer.
        String[] genes = Arrays.copyOf(genes(OrphanetFileProcessor.MINIMUM_PAIRS - 1), OrphanetFileProcessor.MINIMUM_PAIRS);
        genes[genes.length - 1] = gene("G0-PARALOG", ref("Reactome", "P00000"));
        Path file = write(disorder(genes));

        Map<String, Set<String>> result = new OrphanetFileProcessor(file).getSourceToResourceIdentifiers();

        assertEquals(OrphanetFileProcessor.MINIMUM_PAIRS - 1, result.size());
        assertEquals(set("G0", "G0-PARALOG"), result.get("P00000"));
    }

    @Test
    public void aGeneRepeatedUnderSeveralDisordersCountsOnceTowardsTheMinimum() throws IOException {
        String[] disorders = new String[OrphanetFileProcessor.MINIMUM_PAIRS];
        Arrays.fill(disorders, disorder(gene("CHRND", ref("Reactome", "Q07001"))));
        Path file = write(disorders);

        assertThrows(IllegalStateException.class,
            () -> new OrphanetFileProcessor(file).getSourceToResourceIdentifiers());
    }

    @Test
    public void refusesAFileDeclaringAnExternalEntity() throws IOException {
        Path secret = Files.write(tempDir.resolve("secret.txt"), SECRET.getBytes(StandardCharsets.UTF_8));
        Path file = writeRaw("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
            + "<!DOCTYPE NJDBOR [<!ENTITY x SYSTEM \"" + secret.toUri() + "\">]>\n"
            + "<NJDBOR><DisorderList count=\"1\">" + disorder(gene("AK9", ref("Reactome", "&x;")))
            + "</DisorderList></NJDBOR>");

        assertExternalEntityRefused(() -> processor(file).getSourceToResourceIdentifiers(),
            tempDir.resolve("en_product6.xml.transformed.csv"));
    }

    @Test
    public void refusesAFileWithAnExternalDTD() throws IOException {
        Path dtd = Files.write(tempDir.resolve("evil.dtd"),
            ("<!ENTITY x \"" + SECRET + "\">").getBytes(StandardCharsets.UTF_8));
        Path file = writeRaw("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
            + "<!DOCTYPE NJDBOR SYSTEM \"" + dtd.toUri() + "\">\n"
            + "<NJDBOR><DisorderList count=\"1\">" + disorder(gene("AK9", ref("Reactome", "Q5TCS8")))
            + "</DisorderList></NJDBOR>");

        assertExternalEntityRefused(() -> processor(file).getSourceToResourceIdentifiers(),
            tempDir.resolve("en_product6.xml.transformed.csv"));
    }

    @Test
    public void readsAFileWhoseDoctypeHasOnlyInternalDeclarations() throws IOException {
        Path file = writeRaw("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
            + "<!DOCTYPE NJDBOR [<!ENTITY symbol \"AK9\">]>\n"
            + "<NJDBOR><DisorderList count=\"1\">" + disorder(gene("&symbol;", ref("Reactome", "Q5TCS8")))
            + "</DisorderList></NJDBOR>");

        assertEquals(set("AK9"), processor(file).getSourceToResourceIdentifiers().get("Q5TCS8"));
    }

    /** A processor that accepts any file mapping at least one pair, for tests of the mapping itself. */
    private static OrphanetFileProcessor processor(Path file) {
        return new OrphanetFileProcessor(file, 1);
    }

    /** Distinct genes G0, G1, ..., each with one Reactome UniProt reference. */
    private static String[] genes(int count) {
        return IntStream.range(0, count)
            .mapToObj(i -> gene("G" + i, ref("Reactome", String.format("P%05d", i))))
            .toArray(String[]::new);
    }

    /** The XML of a disorder as en_product6.xml lists it, with its genes. */
    private static String disorder(String... genes) {
        return "<Disorder id=\":1\" class=\"Disorder\"><OrphaCode>1</OrphaCode>"
            + "<DisorderGeneAssociationList count=\"" + genes.length + "\">"
            + Arrays.stream(genes)
                .map(gene -> "<DisorderGeneAssociation>" + gene + "</DisorderGeneAssociation>")
                .collect(Collectors.joining())
            + "</DisorderGeneAssociationList></Disorder>";
    }

    private static String gene(String symbol, String... references) {
        return "<Gene id=\":" + symbol.hashCode() + "\" class=\"Gene\"><Name lang=\"en\">" + symbol + " gene</Name>"
            + "<Smb>" + symbol + "</Smb>"
            + "<GeneExternalReferenceSourceAssociationList count=\"" + references.length + "\">"
            + String.join("", references)
            + "</GeneExternalReferenceSourceAssociationList></Gene>";
    }

    private static String ref(String source, String reference) {
        return "<GeneExternalReferenceSourceAssociation id=\":" + reference.hashCode()
            + "\" class=\"GeneExternalReferenceSourceAssociation\">"
            + "<Reference>" + reference + "</Reference>"
            + "<ExternalReferenceSource id=\":" + source.hashCode() + "\" class=\"ExternalReferenceSource\">"
            + "<Source>" + source + "</Source></ExternalReferenceSource>"
            + "</GeneExternalReferenceSourceAssociation>";
    }

    private Path write(String... disorders) throws IOException {
        return writeRaw("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
            + "<NJDBOR date=\"2026-12-14 08:14:04\"><DisorderList count=\"" + disorders.length + "\">"
            + String.join("", disorders)
            + "</DisorderList></NJDBOR>");
    }

    private Path writeRaw(String content) throws IOException {
        return Files.write(tempDir.resolve("en_product6.xml"), content.getBytes(StandardCharsets.UTF_8));
    }

    private static Set<String> set(String... values) {
        return new HashSet<>(Arrays.asList(values));
    }
}
