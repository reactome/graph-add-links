package org.reactome.resource.hmdbmetabolite;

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

public class HMDBMetaboliteFileProcessorTest {

    @TempDir
    Path tempDir;

    @Test
    public void mapsChEBIToHMDBMetabolite() throws IOException {
        Path archive = zip(tempDir.resolve("hmdb_metabolites.zip"), "hmdb_metabolites.xml",
            hmdb(metabolite("HMDB0000001", "50599") + metabolite("HMDB0000002", "")));

        Map<String, Set<String>> result = new HMDBMetaboliteFileProcessor(archive).getSourceToResourceIdentifiers();

        assertEquals(Collections.singletonMap("50599", Collections.singleton("HMDB0000001")), result);
    }

    @Test
    public void refusesAnArchiveWhoseEntryWasRenamed() throws IOException {
        Files.write(tempDir.resolve("hmdb_metabolites.xml"),
            hmdb(metabolite("HMDB0000001", "50599")).getBytes(StandardCharsets.UTF_8));
        Path archive = zip(tempDir.resolve("hmdb_metabolites.zip"), "hmdb_metabolites_2027.xml",
            hmdb(metabolite("HMDB0000009", "1")));

        assertThrows(IOException.class,
            () -> new HMDBMetaboliteFileProcessor(archive).getSourceToResourceIdentifiers());
    }

    @Test
    public void refusesAFileDeclaringAnExternalEntity() throws IOException {
        Path secret = Files.write(tempDir.resolve("secret.txt"), SECRET.getBytes(StandardCharsets.UTF_8));
        String xml = "<?xml version=\"1.0\"?>\n<!DOCTYPE hmdb [<!ENTITY x SYSTEM \"" + secret.toUri() + "\">]>\n"
            + "<hmdb xmlns=\"http://www.hmdb.ca\">" + metabolite("HMDB0000001", "&x;") + "</hmdb>";
        Path archive = zip(tempDir.resolve("hmdb_metabolites.zip"), "hmdb_metabolites.xml", xml);

        assertExternalEntityRefused(() -> new HMDBMetaboliteFileProcessor(archive).getSourceToResourceIdentifiers(),
            tempDir.resolve("hmdb_metabolites.xml.transformed.tsv"));
    }

    private static String hmdb(String metabolites) {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<hmdb xmlns=\"http://www.hmdb.ca\">" + metabolites
            + "</hmdb>";
    }

    private static String metabolite(String accession, String chEBIId) {
        return "<metabolite><accession>" + accession + "</accession><chebi_id>" + chEBIId + "</chebi_id></metabolite>";
    }
}
