package org.reactome.resource.ensemblpeptide;

import org.reactome.fileprocessors.EnsEMBLBioMartUniProtFileProcessor;

import java.nio.file.Path;

/**
 * Maps UniProt accessions to EnsEMBL peptide identifiers, per species, from the EnsEMBL BioMart UniProt files.
 *
 * @author Joel Weiser (joel.weiser@oicr.on.ca)
 * Created 7/8/2024
 */
public class EnsEMBLPeptideFileProcessor extends EnsEMBLBioMartUniProtFileProcessor {
    private static final int ENSEMBL_PEPTIDE_IDENTIFIER_INDEX = 2;

    public EnsEMBLPeptideFileProcessor(Path... uniProtFilePaths) {
        super(uniProtFilePaths);
    }

    @Override
    protected int getEnsEMBLIdentifierIndex() {
        return ENSEMBL_PEPTIDE_IDENTIFIER_INDEX;
    }
}
