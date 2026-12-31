package org.reactome.resource.hpa;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.reactome.utils.TestArchives.zip;

public class HPAFileProcessorTest {

    private static final String HEADER = "Gene\tGene synonym\tEnsembl\tGene description\tUniprot\n";

    @TempDir
    Path tempDir;

    @Test
    public void mapsUniProtToHPA() throws IOException {
        Path archive = zip(tempDir.resolve("proteinatlas.tsv.zip"), "proteinatlas.tsv",
            HEADER + "TSPAN6\tT245\tENSG00000000003\tTetraspanin 6\tO43657\n");

        Map<String, Set<String>> result = new HPAFileProcessor(archive).getSourceToResourceIdentifiers();

        assertEquals(Collections.singletonMap("O43657", Collections.singleton("ENSG00000000003-TSPAN6")), result);
    }

    @Test
    public void refusesAnArchiveWhoseEntryWasRenamed() throws IOException {
        Files.write(tempDir.resolve("proteinatlas.tsv"),
            (HEADER + "TSPAN6\tT245\tENSG00000000003\tTetraspanin 6\tO43657\n").getBytes(StandardCharsets.UTF_8));
        Path archive = zip(tempDir.resolve("proteinatlas.tsv.zip"), "proteinatlas_v25.tsv",
            HEADER + "TNMD\tCHM1L\tENSG00000000005\tTenomodulin\tQ9H2S6\n");

        assertThrows(IOException.class, () -> new HPAFileProcessor(archive).getSourceToResourceIdentifiers());
    }
}
