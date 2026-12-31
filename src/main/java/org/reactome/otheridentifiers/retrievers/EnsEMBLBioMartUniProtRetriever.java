package org.reactome.otheridentifiers.retrievers;

import org.reactome.DownloadInfo;
import org.reactome.otheridentifiers.EnsEMBLBioMartFileWriter;
import org.reactome.otheridentifiers.EnsEMBLBioMartUtils;
import org.reactome.retrievers.SingleRetriever;

import java.io.IOException;
import java.util.List;

/**
 * @author Joel Weiser (joel.weiser@oicr.on.ca)
 * Created 7/8/2024
 */
public class EnsEMBLBioMartUniProtRetriever extends SingleRetriever {

    public EnsEMBLBioMartUniProtRetriever(DownloadInfo.Downloadable downloadable) {
        super(downloadable);
    }

    @Override
    public void downloadFile() throws IOException {
        try (EnsEMBLBioMartFileWriter fileWriter = new EnsEMBLBioMartFileWriter(getDownloadable().getLocalFilePath())) {
            for (String uniProtSearchTerm : getDownloadable().getSearchTerms()) {
                List<String> rows = queryBioMart(getDownloadable().getSpecies(), uniProtSearchTerm);
                validateRows(getDownloadable().getSpecies(), uniProtSearchTerm, rows);
                fileWriter.writeRows(rows);
            }
            fileWriter.save();
        }
    }

    private void validateRows(String bioMartSpeciesName, String searchTerm, List<String> rows) throws IOException {
        for (String row : rows) {
            try {
                EnsEMBLBioMartUtils.validateUniProtRow(row, 0, 1, 2);
            } catch (IllegalArgumentException e) {
                throw new IOException(
                    "EnsEMBL BioMart query " + bioMartSpeciesName + "_gene_ensembl/" + searchTerm + " " +
                    e.getMessage(), e
                );
            }
        }
    }

    // Tests override this to answer without querying BioMart
    protected List<String> queryBioMart(String bioMartSpeciesName, String searchTerm) throws IOException {
        return EnsEMBLBioMartUtils.queryBioMart(bioMartSpeciesName, searchTerm);
    }
}
