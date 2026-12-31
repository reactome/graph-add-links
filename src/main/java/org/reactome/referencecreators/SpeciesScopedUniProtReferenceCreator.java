package org.reactome.referencecreators;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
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
    private static final Logger logger = LogManager.getLogger();

    private final Map<String, Map<String, Set<String>>> speciesToUniProtToResourceIdentifiers;

    /**
     * @param resourceName Name of the resource (e.g. "EnsEMBLGene")
     * @param speciesToUniProtToResourceIdentifiers Map of Reactome species name (Species.displayName) to a map of
     * UniProt accession to the resource identifiers that species lists for it
     */
    public SpeciesScopedUniProtReferenceCreator(
        String resourceName, Map<String, Map<String, Set<String>>> speciesToUniProtToResourceIdentifiers) {

        // The base map holds only the accessions to fetch ReferenceGeneProducts for, with no identifiers, so no
        // lookup by accession alone can return another species' identifiers; they come from the species map
        // (getIdentifierValues)
        super(resourceName, getAccessionsOfEverySpecies(speciesToUniProtToResourceIdentifiers));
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

    /**
     * Not supported: an accession alone does not say whose species' identifiers to give. Use
     * {@link #getIdentifierValues(IdentifierNode)}.
     */
    @Override
    protected Set<String> getIdentifierValues(String sourceIdentifier) {
        throw new UnsupportedOperationException(
            getResourceName() + " identifiers are scoped by species; look them up by ReferenceGeneProduct"
        );
    }

    @Override
    protected List<IdentifierNode> getIdentifierNodes() {
        List<IdentifierNode> identifierNodes = super.getIdentifierNodes();
        logMatchesPerSpecies(identifierNodes);
        return identifierNodes;
    }

    /**
     * Logs, for each species, how many accessions its file maps and how many ReferenceGeneProducts of that species
     * they matched, and warns of a species that matched none: most likely its name here no longer matches its
     * Species.displayName in the graph database, which would silently leave the species without links.
     *
     * @return The species whose accessions matched no ReferenceGeneProduct
     */
    Set<String> logMatchesPerSpecies(List<? extends IdentifierNode> identifierNodes) {
        Map<String, Integer> speciesToMatchCount = countMatchesPerSpecies(identifierNodes);

        Set<String> speciesWithoutMatches = new TreeSet<>();
        for (Map.Entry<String, Map<String, Set<String>>> entry :
            new TreeMap<>(this.speciesToUniProtToResourceIdentifiers).entrySet()) {

            String speciesName = entry.getKey();
            int accessionCount = entry.getValue().size();
            int matchCount = speciesToMatchCount.getOrDefault(speciesName, 0);
            logger.info(getResourceName() + " " + speciesName + ": " + accessionCount + " UniProt accessions, " +
                matchCount + " ReferenceGeneProducts to link");
            // Every species here has accessions: the processor refuses an empty file
            if (matchCount == 0) {
                speciesWithoutMatches.add(speciesName);
                logger.warn(getResourceName() + ": no " + speciesName + " ReferenceGeneProduct matched any of " +
                    accessionCount + " accessions, so that species gets no links. Check that \"" + speciesName +
                    "\" is still its Species.displayName in the graph database");
            }
        }
        return speciesWithoutMatches;
    }

    /**
     * @return Map of species name to the number of its ReferenceGeneProducts that get identifiers, each counted once
     * by dbId: the fetched list can hold one ReferenceGeneProduct more than once
     */
    Map<String, Integer> countMatchesPerSpecies(List<? extends IdentifierNode> identifierNodes) {
        Map<String, Set<Long>> speciesToMatchedDbIds = new HashMap<>();
        for (IdentifierNode identifierNode : identifierNodes) {
            if (!getIdentifierValues(identifierNode).isEmpty()) {
                speciesToMatchedDbIds.computeIfAbsent(
                    ((ReferenceGeneProduct) identifierNode).getSpeciesName(), k -> new HashSet<>()
                ).add(identifierNode.getDbId());
            }
        }
        Map<String, Integer> speciesToMatchCount = new HashMap<>();
        speciesToMatchedDbIds.forEach((speciesName, dbIds) -> speciesToMatchCount.put(speciesName, dbIds.size()));
        return speciesToMatchCount;
    }

    private static Map<String, Set<String>> getAccessionsOfEverySpecies(
        Map<String, Map<String, Set<String>>> speciesToUniProtToResourceIdentifiers) {

        Map<String, Set<String>> accessionsWithoutIdentifiers = new HashMap<>();
        for (Map<String, Set<String>> speciesMap : speciesToUniProtToResourceIdentifiers.values()) {
            for (String accession : speciesMap.keySet()) {
                accessionsWithoutIdentifiers.put(accession, Collections.emptySet());
            }
        }
        return accessionsWithoutIdentifiers;
    }
}
