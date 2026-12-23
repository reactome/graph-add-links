package org.reactome.retrievers;

import org.reactome.DownloadInfo;
import org.reactome.otheridentifiers.retrievers.EnsEMBLBioMartUniProtRetriever;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * @author Joel Weiser (joel.weiser@oicr.on.ca)
 * Created 7/9/2024
 */
public class MultipleFileEnsEMBLBioMartUniProtRetriever implements Retriever {
    private DownloadInfo downloadInfo;

    private List<EnsEMBLBioMartUniProtRetriever> ensEMBLBioMartUniProtRetrievers;

    public MultipleFileEnsEMBLBioMartUniProtRetriever(String resourceName) {
        this.downloadInfo = new DownloadInfo(resourceName);
        this.ensEMBLBioMartUniProtRetrievers = new ArrayList<>();
        for (DownloadInfo.Downloadable downloadable : getDownloadInfo().getDownloadables()) {
            if (downloadable.getLocalFileName().contains("uniprot")) {
                this.ensEMBLBioMartUniProtRetrievers.add(new EnsEMBLBioMartUniProtRetriever(downloadable));
            }
        }
    }

    // Tests give it retrievers that answer without querying BioMart
    MultipleFileEnsEMBLBioMartUniProtRetriever(
        DownloadInfo downloadInfo, List<EnsEMBLBioMartUniProtRetriever> ensEMBLBioMartUniProtRetrievers) {

        this.downloadInfo = downloadInfo;
        this.ensEMBLBioMartUniProtRetrievers = ensEMBLBioMartUniProtRetrievers;
    }

    // Every species is tried even when one fails, so one species' failure never keeps the others' files stale
    @Override
    public void downloadFiles() throws IOException {
        DownloadFailures downloadFailures = new DownloadFailures();
        for (EnsEMBLBioMartUniProtRetriever ensEMBLBioMartUniProtRetriever : this.ensEMBLBioMartUniProtRetrievers) {
            downloadFailures.run(
                ensEMBLBioMartUniProtRetriever.getDownloadable().getLocalFileName(),
                ensEMBLBioMartUniProtRetriever::downloadFileIfNeeded
            );
        }
        downloadFailures.throwIfAny();
    }

    @Override
    public DownloadInfo getDownloadInfo() {
        return this.downloadInfo;
    }
}
