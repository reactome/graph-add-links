package org.reactome.resource.ensemblpeptide;

import org.reactome.referencecreators.SpeciesScopedUniProtReferenceCreator;

import java.util.Map;
import java.util.Set;

/**
 * @author Joel Weiser (joel.weiser@oicr.on.ca)
 * Created 7/8/2024
 */
public class EnsEMBLPeptideReferenceCreator extends SpeciesScopedUniProtReferenceCreator {

    /**
     * @param speciesToUniProtToResourceIdentifiers Map of Reactome species name to a map of UniProt accession to
     * EnsEMBL peptide identifiers, as EnsEMBLBioMartUniProtFileProcessor.getSpeciesToUniProtToEnsEMBLIdentifiers gives
     */
    public EnsEMBLPeptideReferenceCreator(Map<String, Map<String, Set<String>>> speciesToUniProtToResourceIdentifiers) {
        super("EnsEMBLPeptide", speciesToUniProtToResourceIdentifiers);
    }
}
