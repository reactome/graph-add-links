package org.reactome.fileprocessors;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.reactome.resource.ensemblgene.EnsEMBLGeneFileProcessor;
import org.reactome.resource.ensemblpeptide.EnsEMBLPeptideFileProcessor;
import org.reactome.resource.ensembltranscript.EnsEMBLTranscriptFileProcessor;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The EnsEMBL Gene, Transcript and Peptide processors keep each species' BioMart UniProt file apart (#57): EnsEMBL
 * BioMart can list another species' UniProt accession for a gene, and merging the species into one map replaced or
 * attached another species' Ensembl identifiers.
 */
public class EnsEMBLBioMartUniProtFileProcessorTest {

    @TempDir
    Path tempDir;

    // Mirrors EnsEMBL BioMart data (as in OtherIdentifiersFileProcessorTest): fly gene FBgn0035148 lists mouse
    // Swiss-Prot accession Q9DBG9
    private Path mouseUniProt() throws IOException {
        return write("mmusculus_uniprot",
            "ENSMUSG00000040158\tENSMUST00000040687\tENSMUSP00000047410\tQ9DBG9");
    }

    private Path flyUniProt() throws IOException {
        return write("dmelanogaster_uniprot",
            "FBgn0035148\tFBtr0072559\tFBpp0072458\tQ9DBG9",
            "FBgn0035148\tFBtr0072559\tFBpp0072458\tQ9W0P4");
    }

    @Test
    public void speciesAreKeptApartWhateverTheFileOrder() throws IOException {
        Path mouse = mouseUniProt();
        Path fly = flyUniProt();

        for (Path[] files : Arrays.asList(new Path[] {mouse, fly}, new Path[] {fly, mouse})) {
            Map<String, Map<String, Set<String>>> result =
                new EnsEMBLGeneFileProcessor(files).getSpeciesToUniProtToEnsEMBLIdentifiers();

            assertEquals(set("ENSMUSG00000040158"), result.get("Mus musculus").get("Q9DBG9"));
            // The fly gene's mapping for the mouse accession stays under fly, where no fly ReferenceGeneProduct
            // uses it
            assertEquals(set("FBgn0035148"), result.get("Drosophila melanogaster").get("Q9DBG9"));
            assertEquals(set("FBgn0035148"), result.get("Drosophila melanogaster").get("Q9W0P4"));
            assertFalse(result.get("Mus musculus").containsKey("Q9W0P4"));
        }
    }

    @Test
    public void noMappingThatCombinesSpeciesIsOffered() throws IOException {
        // A combined mapping would give the mouse accession the fly gene
        assertThrows(UnsupportedOperationException.class,
            () -> new EnsEMBLGeneFileProcessor(flyUniProt(), mouseUniProt()).getSourceToResourceIdentifiers());
    }

    @Test
    public void transcriptAndPeptideProcessorsReadTheirOwnColumn() throws IOException {
        Path mouse = mouseUniProt();

        assertEquals(set("ENSMUST00000040687"), new EnsEMBLTranscriptFileProcessor(mouse)
            .getSpeciesToUniProtToEnsEMBLIdentifiers().get("Mus musculus").get("Q9DBG9"));
        assertEquals(set("ENSMUSP00000047410"), new EnsEMBLPeptideFileProcessor(mouse)
            .getSpeciesToUniProtToEnsEMBLIdentifiers().get("Mus musculus").get("Q9DBG9"));
    }

    @Test
    public void twoFilesForOneSpeciesAreRefused() throws IOException {
        Path mouse = mouseUniProt();
        Path secondMouse = write("mmusculus_uniprot_copy",
            "ENSMUSG00000000001\tENSMUST00000000001\tENSMUSP00000000001\tP00001");

        assertThrows(IllegalStateException.class,
            () -> new EnsEMBLGeneFileProcessor(mouse, secondMouse).getSpeciesToUniProtToEnsEMBLIdentifiers());
    }

    @Test
    public void unknownSpeciesIsRefused() throws IOException {
        Path unknown = write("notaspecies_uniprot",
            "ENSXXXG00000000001\tENSXXXT00000000001\tENSXXXP00000000001\tP00001");

        assertThrows(IllegalArgumentException.class,
            () -> new EnsEMBLGeneFileProcessor(unknown).getSpeciesToUniProtToEnsEMBLIdentifiers());
    }

    @Test
    public void lineWithTooFewColumnsIsRefusedNamingFileAndLine() throws IOException {
        Path mouse = write("mmusculus_uniprot",
            "ENSMUSG00000040158\tENSMUST00000040687\tENSMUSP00000047410\tQ9DBG9",
            "ENSMUSG00000000001\tENSMUST00000000001\tENSMUSP00000000001");

        IOException e = assertThrows(IOException.class,
            () -> new EnsEMBLGeneFileProcessor(mouse).getSpeciesToUniProtToEnsEMBLIdentifiers());
        assertTrue(e.getMessage().contains(mouse.toString()) && e.getMessage().contains("line 2"), e.getMessage());
    }

    @Test
    public void lineWithTooManyColumnsIsRefused() throws IOException {
        Path mouse = write("mmusculus_uniprot",
            "ENSMUSG00000040158\tENSMUST00000040687\tENSMUSP00000047410\tQ9DBG9\textra");

        IOException e = assertThrows(IOException.class,
            () -> new EnsEMBLGeneFileProcessor(mouse).getSpeciesToUniProtToEnsEMBLIdentifiers());
        assertTrue(e.getMessage().contains(mouse.toString()) && e.getMessage().contains("line 1"), e.getMessage());
    }

    @Test
    public void lineWithATrailingTabIsRefused() throws IOException {
        // An empty fifth column is still a fifth column: BioMart was asked for exactly four (#66)
        Path mouse = write("mmusculus_uniprot",
            "ENSMUSG00000040158\tENSMUST00000040687\tENSMUSP00000047410\tQ9DBG9\t");

        IOException e = assertThrows(IOException.class,
            () -> new EnsEMBLGeneFileProcessor(mouse).getSpeciesToUniProtToEnsEMBLIdentifiers());
        assertTrue(e.getMessage().contains(mouse.toString()) && e.getMessage().contains("line 1"), e.getMessage());
    }

    @Test
    public void emptyFileIsRefused() throws IOException {
        Path emptyMouse = write("mmusculus_uniprot");

        IOException e = assertThrows(IOException.class,
            () -> new EnsEMBLGeneFileProcessor(flyUniProt(), emptyMouse).getSpeciesToUniProtToEnsEMBLIdentifiers());
        assertTrue(e.getMessage().contains(emptyMouse.toString()), e.getMessage());
    }

    @Test
    public void emptyEnsEMBLIdentifierOrAccessionIsRefused() throws IOException {
        Path noPeptide = write("mmusculus_uniprot",
            "ENSMUSG00000040158\tENSMUST00000040687\t\tQ9DBG9");
        // The gene column is there, so only the peptide processor reads the empty column
        assertEquals(set("ENSMUSG00000040158"), new EnsEMBLGeneFileProcessor(noPeptide)
            .getSpeciesToUniProtToEnsEMBLIdentifiers().get("Mus musculus").get("Q9DBG9"));
        IOException e = assertThrows(IOException.class,
            () -> new EnsEMBLPeptideFileProcessor(noPeptide).getSpeciesToUniProtToEnsEMBLIdentifiers());
        assertTrue(e.getMessage().contains(noPeptide.toString()) && e.getMessage().contains("line 1"),
            e.getMessage());

        Path noAccession = write("rnorvegicus_uniprot",
            "ENSRNOG00000000001\tENSRNOT00000000001\tENSRNOP00000000001\t ");
        assertThrows(IOException.class,
            () -> new EnsEMBLGeneFileProcessor(noAccession).getSpeciesToUniProtToEnsEMBLIdentifiers());
    }

    private Path write(String fileName, String... lines) throws IOException {
        return Files.write(tempDir.resolve(fileName), Arrays.asList(lines));
    }

    private static Set<String> set(String... values) {
        return new HashSet<>(Arrays.asList(values));
    }
}
