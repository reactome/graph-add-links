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
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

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

        Map<String, Set<String>> result = new OrphanetFileProcessor(file).getSourceToResourceIdentifiers();

        assertEquals(set("AK9"), result.get("Q5TCS8"));
        assertEquals(set("CHRND"), result.get("Q07001"));
        assertEquals(set("Q5TCS8", "Q07001"), result.keySet(), "only Reactome references are keys");
    }

    @Test
    public void keepsEveryReactomeReferenceOfAGene() throws IOException {
        Path file = write(disorder(gene("TOR1AIP1", ref("Reactome", "Q5JTV8"), ref("Reactome", "Q5JTV8-2"))));

        Map<String, Set<String>> result = new OrphanetFileProcessor(file).getSourceToResourceIdentifiers();

        assertEquals(set("Q5JTV8", "Q5JTV8-2"), result.keySet());
    }

    @Test
    public void skipsReactomeStableIdentifiers() throws IOException {
        Path file = write(disorder(gene("AGA", ref("Reactome", "R-HSA-6788784"), ref("Reactome", "P20933"))));

        Map<String, Set<String>> result = new OrphanetFileProcessor(file).getSourceToResourceIdentifiers();

        assertEquals(set("P20933"), result.keySet());
    }

    @Test
    public void aGeneListedUnderSeveralDisordersIsMappedOnce() throws IOException {
        Path file = write(
            disorder(gene("CHRND", ref("Reactome", "Q07001"))),
            disorder(gene("CHRND", ref("Reactome", "Q07001")))
        );

        Map<String, Set<String>> result = new OrphanetFileProcessor(file).getSourceToResourceIdentifiers();

        assertEquals(Collections.singletonMap("Q07001", set("CHRND")), result);
    }

    @Test
    public void refusesAFileWithNoReactomeUniProtReference() throws IOException {
        Path file = write(disorder(gene("AK9", ref("SwissProt", "Q5TCS8"), ref("Reactome", "R-HSA-6788784"))));

        assertThrows(IllegalStateException.class,
            () -> new OrphanetFileProcessor(file).getSourceToResourceIdentifiers());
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
            () -> new OrphanetFileProcessor(file).getSourceToResourceIdentifiers());
    }

    @Test
    public void refusesAnHTMLErrorPage() throws IOException {
        Path file = writeRaw("<html><body><h1>404 Not Found</h1><p>The page<br>was not found</p></body></html>");

        assertThrows(RuntimeException.class,
            () -> new OrphanetFileProcessor(file).getSourceToResourceIdentifiers());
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
