package org.reactome.referencecreators;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.reactome.graphdb.MockGraphDatabaseSession;
import org.reactome.graphnodes.IdentifierNode;
import org.reactome.graphnodes.ReferenceGeneProduct;
import org.reactome.resource.ensemblgene.EnsEMBLGeneReferenceCreator;
import org.reactome.resource.ensemblpeptide.EnsEMBLPeptideReferenceCreator;
import org.reactome.resource.ensembltranscript.EnsEMBLTranscriptReferenceCreator;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * A ReferenceGeneProduct gets Ensembl identifiers only from its own species' BioMart file (#57).
 */
@ExtendWith({MockReferenceDatabaseParsing.class, MockGraphDatabaseSession.class})
public class SpeciesScopedUniProtReferenceCreatorTest {

    private static Map<String, Map<String, Set<String>>> speciesToUniProtToEnsEMBLIdentifiers() {
        Map<String, Map<String, Set<String>>> speciesMap = new HashMap<>();
        speciesMap.computeIfAbsent("Mus musculus", k -> new HashMap<>())
            .put("Q9DBG9", set("ENSMUSG00000040158"));
        // A fly gene listing the mouse accession, and a pig gene listing a human accession
        speciesMap.computeIfAbsent("Drosophila melanogaster", k -> new HashMap<>())
            .put("Q9DBG9", set("FBgn0035148"));
        speciesMap.computeIfAbsent("Sus scrofa", k -> new HashMap<>())
            .put("P04637", set("ENSSSCG00000017893"));
        return speciesMap;
    }

    @Test
    public void referenceGeneProductGetsOnlyItsOwnSpeciesIdentifiers() {
        SpeciesScopedUniProtReferenceCreator creator =
            new SpeciesScopedUniProtReferenceCreator("EnsEMBLGene", speciesToUniProtToEnsEMBLIdentifiers());

        assertEquals(set("ENSMUSG00000040158"),
            creator.getIdentifierValues(referenceGeneProduct("Q9DBG9", "Mus musculus")));
    }

    @Test
    public void accessionListedOnlyByAnotherSpeciesGetsNothing() {
        SpeciesScopedUniProtReferenceCreator creator =
            new SpeciesScopedUniProtReferenceCreator("EnsEMBLGene", speciesToUniProtToEnsEMBLIdentifiers());

        // Human P04637 is listed only by a pig gene: no pig Ensembl link for the human protein
        assertEquals(Collections.emptySet(),
            creator.getIdentifierValues(referenceGeneProduct("P04637", "Homo sapiens")));
        // A species with no BioMart file at all
        assertEquals(Collections.emptySet(),
            creator.getIdentifierValues(referenceGeneProduct("Q9DBG9", "Gallus gallus")));
    }

    @Test
    public void nodeThatIsNotAReferenceGeneProductGetsNothing() {
        SpeciesScopedUniProtReferenceCreator creator =
            new SpeciesScopedUniProtReferenceCreator("EnsEMBLGene", speciesToUniProtToEnsEMBLIdentifiers());
        IdentifierNode node = mock(IdentifierNode.class);
        when(node.getIdentifier()).thenReturn("Q9DBG9");

        assertEquals(Collections.emptySet(), creator.getIdentifierValues(node));
    }

    @Test
    public void sourceIdentifiersAreEveryAccessionOfEverySpeciesWithoutIdentifiers() {
        SpeciesScopedUniProtReferenceCreator creator =
            new SpeciesScopedUniProtReferenceCreator("EnsEMBLGene", speciesToUniProtToEnsEMBLIdentifiers());

        assertEquals(set("Q9DBG9", "P04637"), creator.getSourceIdentifierToReferenceIdentifiers().keySet());
        // Only the accessions, to fetch ReferenceGeneProducts with: no identifiers that could be used without a
        // species
        for (Set<String> identifiers : creator.getSourceIdentifierToReferenceIdentifiers().values()) {
            assertTrue(identifiers.isEmpty());
        }
        assertThrows(UnsupportedOperationException.class, () -> creator.getIdentifierValues("Q9DBG9"));
    }

    @Test
    public void speciesWhoseAccessionsMatchNoReferenceGeneProductIsReported() {
        SpeciesScopedUniProtReferenceCreator creator =
            new SpeciesScopedUniProtReferenceCreator("EnsEMBLGene", speciesToUniProtToEnsEMBLIdentifiers());

        // A mouse ReferenceGeneProduct matches; the fly one is under a name the BioMart map does not use, and no pig
        // ReferenceGeneProduct was fetched
        Set<String> speciesWithoutMatches = creator.logMatchesPerSpecies(Arrays.asList(
            referenceGeneProduct("Q9DBG9", "Mus musculus"),
            referenceGeneProduct("Q9DBG9", "Drosophila melanogaster (fruit fly)"),
            referenceGeneProduct("P04637", "Homo sapiens")));

        assertEquals(set("Drosophila melanogaster", "Sus scrofa"), speciesWithoutMatches);
    }

    @Test
    public void matchesAreCountedOncePerReferenceGeneProduct() {
        SpeciesScopedUniProtReferenceCreator creator =
            new SpeciesScopedUniProtReferenceCreator("EnsEMBLGene", speciesToUniProtToEnsEMBLIdentifiers());
        ReferenceGeneProduct mouse = referenceGeneProduct("Q9DBG9", "Mus musculus");
        when(mouse.getDbId()).thenReturn(1L);
        ReferenceGeneProduct mouseIsoform = referenceGeneProduct("Q9DBG9", "Mus musculus");
        when(mouseIsoform.getDbId()).thenReturn(2L);
        ReferenceGeneProduct fly = referenceGeneProduct("Q9DBG9", "Drosophila melanogaster");
        when(fly.getDbId()).thenReturn(3L);

        // The fetched list can hold one ReferenceGeneProduct more than once
        Map<String, Integer> expected = new HashMap<>();
        expected.put("Mus musculus", 2);
        expected.put("Drosophila melanogaster", 1);
        assertEquals(expected, creator.countMatchesPerSpecies(Arrays.asList(mouse, mouse, mouseIsoform, fly, fly)));
    }

    @Test
    public void ensEMBLCreatorsTakeTheSpeciesMapAsMainBuildsThem() throws Exception {
        Map<String, Map<String, Set<String>>> speciesMap = speciesToUniProtToEnsEMBLIdentifiers();

        // Main finds each creator by name and calls its Map constructor with the processor's species map
        for (Class<?> creatorClass : Arrays.asList(EnsEMBLGeneReferenceCreator.class,
            EnsEMBLTranscriptReferenceCreator.class, EnsEMBLPeptideReferenceCreator.class)) {

            Object creator = creatorClass.getDeclaredConstructor(Map.class).newInstance(speciesMap);

            assertTrue(creator instanceof SpeciesScopedUniProtReferenceCreator, creatorClass.getSimpleName());
            assertEquals(set("ENSMUSG00000040158"), ((SpeciesScopedUniProtReferenceCreator) creator)
                .getIdentifierValues(referenceGeneProduct("Q9DBG9", "Mus musculus")));
        }
    }

    private static ReferenceGeneProduct referenceGeneProduct(String accession, String speciesName) {
        // Mocked so no graph database is needed to build one
        ReferenceGeneProduct referenceGeneProduct = mock(ReferenceGeneProduct.class);
        when(referenceGeneProduct.getIdentifier()).thenReturn(accession);
        when(referenceGeneProduct.getSpeciesName()).thenReturn(speciesName);
        return referenceGeneProduct;
    }

    private static Set<String> set(String... values) {
        return new HashSet<>(Arrays.asList(values));
    }
}
