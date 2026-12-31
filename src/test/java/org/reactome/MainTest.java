package org.reactome;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.reactome.fileprocessors.FileProcessor;
import org.reactome.resource.ensemblgene.EnsEMBLGeneFileProcessor;
import org.reactome.resource.ensemblpeptide.EnsEMBLPeptideFileProcessor;
import org.reactome.resource.ensembltranscript.EnsEMBLTranscriptFileProcessor;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

public class MainTest {

    @TempDir
    Path tempDir;

    @Test
    public void ensEMBLCreatorsAreGivenTheMappingPerSpecies() throws IOException {
        Path mouse = Files.write(tempDir.resolve("mmusculus_uniprot"),
            Collections.singletonList("ENSMUSG00000040158\tENSMUST00000040687\tENSMUSP00000047410\tQ9DBG9"));

        // #57: the creators must get the mapping per species, never one that combines species
        assertEquals(Collections.singletonMap("Mus musculus",
                Collections.singletonMap("Q9DBG9", Collections.singleton("ENSMUSG00000040158"))),
            Main.getIdentifierCreatorMapping(new EnsEMBLGeneFileProcessor(mouse)));
        assertEquals(Collections.singleton("Mus musculus"),
            Main.getIdentifierCreatorMapping(new EnsEMBLTranscriptFileProcessor(mouse)).keySet());
        assertEquals(Collections.singleton("Mus musculus"),
            Main.getIdentifierCreatorMapping(new EnsEMBLPeptideFileProcessor(mouse)).keySet());
    }

    @Test
    public void otherCreatorsAreGivenTheSourceToResourceIdentifiers() throws IOException {
        Map<String, Set<String>> sourceToResourceIdentifiers =
            Collections.singletonMap("P04637", Collections.singleton("7157"));
        FileProcessor fileProcessor = () -> sourceToResourceIdentifiers;

        assertSame(sourceToResourceIdentifiers, Main.getIdentifierCreatorMapping(fileProcessor));
    }
}
