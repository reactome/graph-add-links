package org.reactome.resource.otheridentifiers;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

public class OtherIdentifiersFileProcessorTest {

    private Path tempDir;

    @BeforeEach
    public void createTempDir() throws IOException {
        tempDir = Files.createTempDirectory("other-identifiers-test");
    }

    @AfterEach
    public void deleteTempDir() throws IOException {
        try (Stream<Path> paths = Files.walk(tempDir)) {
            paths.sorted(Comparator.reverseOrder()).forEach(path -> path.toFile().delete());
        }
    }

    @Test
    public void crossSpeciesUniProtAccessionDoesNotLeakIdentifiersBetweenSpecies() throws IOException {
        // Mirrors EnsEMBL BioMart data: fly gene FBgn0035148 lists mouse Swiss-Prot accession Q9DBG9
        Path mouseUniProt = write("mmusculus_uniprot",
            "ENSMUSG00000040158\tENSMUST00000040687\tENSMUSP00000047410\tQ9DBG9");
        Path flyUniProt = write("dmelanogaster_uniprot",
            "FBgn0035148\tFBtr0072559\tFBpp0072458\tQ9DBG9",
            "FBgn0035148\tFBtr0072559\tFBpp0072458\tQ9W0P4");
        Path mouseOther = write("mmusculus_microarray_go_ncbi_ids",
            "ENSMUSG00000040158\tENSMUST00000040687\tENSMUSP00000047410\t1415670_at",
            "ENSMUSG00000040158\tENSMUST00000040687\tENSMUSP00000047410\t68598");
        Path flyOther = write("dmelanogaster_microarray_go_ncbi_ids",
            "FBgn0035148\tFBtr0072559\tFBpp0072458\t1638846_at",
            "FBgn0035148\tFBtr0072559\tFBpp0072458\t38077");

        Map<String, Map<String, Set<String>>> result = new OtherIdentifiersFileProcessor(
            Arrays.asList(flyUniProt, mouseUniProt), Arrays.asList(flyOther, mouseOther)
        ).getSpeciesToUniProtToOtherIdentifiers();

        assertEquals(set("1415670_at", "68598"), result.get("Mus musculus").get("Q9DBG9"));
        assertEquals(set("1638846_at", "38077"), result.get("Drosophila melanogaster").get("Q9W0P4"));
        // The fly mapping for the mouse accession stays under fly, where no fly ReferenceGeneProduct uses it
        assertEquals(set("1638846_at", "38077"), result.get("Drosophila melanogaster").get("Q9DBG9"));
    }

    @Test
    public void speciesWithoutOtherIdentifiersFileIsOmitted() throws IOException {
        Path ratUniProt = write("rnorvegicus_uniprot",
            "ENSRNOG00000030644\tENSRNOT00000047550\tENSRNOP00000049172\tP03889");

        Map<String, Map<String, Set<String>>> result = new OtherIdentifiersFileProcessor(
            Collections.singletonList(ratUniProt), Collections.emptyList()
        ).getSpeciesToUniProtToOtherIdentifiers();

        assertTrue(result.isEmpty());
    }

    @Test
    public void unknownSpeciesFails() throws IOException {
        Path unknown = write("xlaevis_uniprot", "G\tT\tP\tQ00001");

        OtherIdentifiersFileProcessor processor = new OtherIdentifiersFileProcessor(
            Collections.singletonList(unknown), Collections.emptyList()
        );

        assertThrows(IllegalArgumentException.class, processor::getSpeciesToUniProtToOtherIdentifiers);
    }

    @Test
    public void unscopedMappingIsNotSupported() {
        OtherIdentifiersFileProcessor processor =
            new OtherIdentifiersFileProcessor(Collections.emptyList(), Collections.emptyList());

        assertThrows(UnsupportedOperationException.class, processor::getSourceToResourceIdentifiers);
    }

    private Path write(String fileName, String... lines) throws IOException {
        return Files.write(tempDir.resolve(fileName), Arrays.asList(lines));
    }

    private static Set<String> set(String... values) {
        return new HashSet<>(Arrays.asList(values));
    }
}
