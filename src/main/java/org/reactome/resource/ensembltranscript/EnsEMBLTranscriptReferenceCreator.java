package org.reactome.resource.ensembltranscript;

import org.reactome.referencecreators.SpeciesScopedUniProtReferenceCreator;

import java.util.Map;
import java.util.Set;

/**
 * @author Joel Weiser (joel.weiser@oicr.on.ca)
 * Created 7/8/2024
 */
public class EnsEMBLTranscriptReferenceCreator extends SpeciesScopedUniProtReferenceCreator {

    /**
     * @param speciesToUniProtToResourceIdentifiers Map of Reactome species name to a map of UniProt accession to
     * EnsEMBL transcript identifiers, as EnsEMBLBioMartUniProtFileProcessor.getSpeciesToUniProtToEnsEMBLIdentifiers gives
     */
    public EnsEMBLTranscriptReferenceCreator(Map<String, Map<String, Set<String>>> speciesToUniProtToResourceIdentifiers) {
        super("EnsEMBLTranscript", speciesToUniProtToResourceIdentifiers);
    }
}
