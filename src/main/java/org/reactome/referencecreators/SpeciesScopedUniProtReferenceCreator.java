package org.reactome.referencecreators;

import org.reactome.graphnodes.IdentifierNode;
import org.reactome.graphnodes.ReferenceGeneProduct;

import java.util.*;

/**
 * Links ReferenceGeneProducts to resource identifiers listed per species, giving each ReferenceGeneProduct only
 * the identifiers its own species lists for its UniProt accession.
 *
 * A UniProt accession does not say which species' file listed it, and EnsEMBL BioMart can list another species'
 * accession for a gene (e.g. fly gene FBgn0035148 lists mouse Q9DBG9). Matching by accession alone would link the
 * mouse ReferenceGeneProduct to the fly gene (#57), so the lookup is by species and accession, as
 * OtherIdentifiersCreator does.
 */
public class SpeciesScopedUniProtReferenceCreator extends UniProtDatabaseIdentifierReferenceCreator {
    private final Map<String, Map<String, Set<String>>> speciesToUniProtToResourceIdentifiers;

    /**
     * @param resourceName Name of the resource (e.g. "EnsEMBLGene")
     * @param speciesToUniProtToResourceIdentifiers Map of Reactome species name (Species.displayName) to a map of
     * UniProt accession to the resource identifiers that species lists for it
     */
    public SpeciesScopedUniProtReferenceCreator(
        String resourceName, Map<String, Map<String, Set<String>>> speciesToUniProtToResourceIdentifiers) {

        // The combined map gives the accessions to fetch ReferenceGeneProducts for; the identifiers to link come
        // from the species map (getIdentifierValues)
        super(resourceName, combineSpecies(speciesToUniProtToResourceIdentifiers));
        this.speciesToUniProtToResourceIdentifiers = speciesToUniProtToResourceIdentifiers;
    }

    /**
     * @return The resource identifiers the node's species lists for its accession; none if the node is not a
     * ReferenceGeneProduct or its species lists none
     */
    @Override
    protected Set<String> getIdentifierValues(IdentifierNode identifierNode) {
        if (!(identifierNode instanceof ReferenceGeneProduct)) {
            return Collections.emptySet();
        }
        String speciesName = ((ReferenceGeneProduct) identifierNode).getSpeciesName();
        Set<String> resourceIdentifiers = this.speciesToUniProtToResourceIdentifiers
            .getOrDefault(speciesName, Collections.emptyMap())
            .get(identifierNode.getIdentifier());
        return resourceIdentifiers != null ? new HashSet<>(resourceIdentifiers) : Collections.emptySet();
    }

    private static Map<String, Set<String>> combineSpecies(
        Map<String, Map<String, Set<String>>> speciesToUniProtToResourceIdentifiers) {

        Map<String, Set<String>> uniProtToResourceIdentifiers = new HashMap<>();
        for (Map<String, Set<String>> speciesMap : speciesToUniProtToResourceIdentifiers.values()) {
            for (Map.Entry<String, Set<String>> entry : speciesMap.entrySet()) {
                uniProtToResourceIdentifiers.computeIfAbsent(entry.getKey(), k -> new HashSet<>())
                    .addAll(entry.getValue());
            }
        }
        return uniProtToResourceIdentifiers;
    }
}
