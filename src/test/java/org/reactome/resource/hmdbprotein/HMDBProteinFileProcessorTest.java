package org.reactome.resource.hmdbprotein;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.reactome.utils.ExternalEntityAssertions.SECRET;
import static org.reactome.utils.ExternalEntityAssertions.assertExternalEntityRefused;
import static org.reactome.utils.TestArchives.zip;

public class HMDBProteinFileProcessorTest {

    @TempDir
    Path tempDir;

    @Test
    public void mapsUniProtToHMDBProtein() throws IOException {
        Path archive = zip(tempDir.resolve("hmdb_proteins.zip"), "hmdb_proteins.xml",
            hmdb(protein("HMDBP00001", "P21549")));

        Map<String, Set<String>> result = new HMDBProteinFileProcessor(archive).getSourceToResourceIdentifiers();

        assertEquals(Collections.singletonMap("P21549", Collections.singleton("HMDBP00001")), result);
    }

    @Test
    public void refusesAnArchiveWhoseEntryWasRenamed() throws IOException {
        Files.write(tempDir.resolve("hmdb_proteins.xml"),
            hmdb(protein("HMDBP00001", "P21549")).getBytes(StandardCharsets.UTF_8));
        Path archive = zip(tempDir.resolve("hmdb_proteins.zip"), "hmdb_proteins_2027.xml",
            hmdb(protein("HMDBP00009", "Q99999")));

        assertThrows(IOException.class, () -> new HMDBProteinFileProcessor(archive).getSourceToResourceIdentifiers());
    }

    @Test
    public void refusesAFileDeclaringAnExternalEntity() throws IOException {
        Path secret = Files.write(tempDir.resolve("secret.txt"), SECRET.getBytes(StandardCharsets.UTF_8));
        String xml = "<?xml version=\"1.0\"?>\n<!DOCTYPE hmdb [<!ENTITY x SYSTEM \"" + secret.toUri() + "\">]>\n"
            + "<hmdb xmlns=\"http://www.hmdb.ca\">" + protein("HMDBP00001", "&x;") + "</hmdb>";
        Path archive = zip(tempDir.resolve("hmdb_proteins.zip"), "hmdb_proteins.xml", xml);

        assertExternalEntityRefused(() -> new HMDBProteinFileProcessor(archive).getSourceToResourceIdentifiers(),
            tempDir.resolve("hmdb_proteins.xml.transformed.tsv"));
    }

    private static String hmdb(String proteins) {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<hmdb xmlns=\"http://www.hmdb.ca\">" + proteins + "</hmdb>";
    }

    private static String protein(String accession, String uniProtId) {
        return "<protein><accession>" + accession + "</accession><uniprot_id>" + uniProtId + "</uniprot_id></protein>";
    }
}
