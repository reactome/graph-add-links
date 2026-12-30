package org.reactome.resource.ensembltranscript;

import org.reactome.fileprocessors.EnsEMBLBioMartUniProtFileProcessor;

import java.nio.file.Path;

/**
 * Maps UniProt accessions to EnsEMBL transcript identifiers, per species, from the EnsEMBL BioMart UniProt files.
 *
 * @author Joel Weiser (joel.weiser@oicr.on.ca)
 * Created 7/8/2024
 */
public class EnsEMBLTranscriptFileProcessor extends EnsEMBLBioMartUniProtFileProcessor {
    private static final int ENSEMBL_TRANSCRIPT_IDENTIFIER_INDEX = 1;

    public EnsEMBLTranscriptFileProcessor(Path... uniProtFilePaths) {
        super(uniProtFilePaths);
    }

    @Override
    protected int getEnsEMBLIdentifierIndex() {
        return ENSEMBL_TRANSCRIPT_IDENTIFIER_INDEX;
    }
}
