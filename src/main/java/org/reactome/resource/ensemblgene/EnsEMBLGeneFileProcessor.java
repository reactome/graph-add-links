package org.reactome.resource.ensemblgene;

import org.reactome.fileprocessors.EnsEMBLBioMartUniProtFileProcessor;

import java.nio.file.Path;

/**
 * Maps UniProt accessions to EnsEMBL gene identifiers, per species, from the EnsEMBL BioMart UniProt files.
 *
 * @author Joel Weiser (joel.weiser@oicr.on.ca)
 * Created 7/8/2024
 */
public class EnsEMBLGeneFileProcessor extends EnsEMBLBioMartUniProtFileProcessor {
    private static final int ENSEMBL_GENE_IDENTIFIER_INDEX = 0;

    public EnsEMBLGeneFileProcessor(Path... uniProtFilePaths) {
        super(uniProtFilePaths);
    }

    @Override
    protected int getEnsEMBLIdentifierIndex() {
        return ENSEMBL_GENE_IDENTIFIER_INDEX;
    }
}
