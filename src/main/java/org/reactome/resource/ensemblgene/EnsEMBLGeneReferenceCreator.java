package org.reactome.resource.ensemblgene;

import org.reactome.referencecreators.SpeciesScopedUniProtReferenceCreator;

import java.util.Map;
import java.util.Set;

/**
 * @author Joel Weiser (joel.weiser@oicr.on.ca)
 * Created 7/8/2024
 */
public class EnsEMBLGeneReferenceCreator extends SpeciesScopedUniProtReferenceCreator {

    /**
     * @param speciesToUniProtToResourceIdentifiers Map of Reactome species name to a map of UniProt accession to
     * EnsEMBL gene identifiers, as EnsEMBLBioMartUniProtFileProcessor.getSpeciesToUniProtToEnsEMBLIdentifiers gives
     */
    public EnsEMBLGeneReferenceCreator(Map<String, Map<String, Set<String>>> speciesToUniProtToResourceIdentifiers) {
        super("EnsEMBLGene", speciesToUniProtToResourceIdentifiers);
    }
}
