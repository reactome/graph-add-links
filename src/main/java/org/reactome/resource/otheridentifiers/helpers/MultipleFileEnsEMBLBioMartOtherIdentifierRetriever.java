package org.reactome.resource.otheridentifiers.helpers;

import org.reactome.DownloadInfo;
import org.reactome.retrievers.DownloadFailures;
import org.reactome.retrievers.Retriever;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * @author Joel Weiser (joel.weiser@oicr.on.ca)
 * Created 7/11/2024
 */
public class MultipleFileEnsEMBLBioMartOtherIdentifierRetriever implements Retriever {
    private DownloadInfo downloadInfo;

    private List<EnsEMBLBioMartOtherIdentifiersRetriever> ensEMBLBioMartOtherIdentifiersRetrievers;

    public MultipleFileEnsEMBLBioMartOtherIdentifierRetriever(String resourceName) {
        this.downloadInfo = new DownloadInfo(resourceName);
        this.ensEMBLBioMartOtherIdentifiersRetrievers = new ArrayList<>();
        for (DownloadInfo.Downloadable downloadable : getDownloadInfo().getDownloadables()) {
            if (downloadable.getLocalFileName().contains("microarray_go_ncbi_ids")) {
                this.ensEMBLBioMartOtherIdentifiersRetrievers.add(
                    new EnsEMBLBioMartOtherIdentifiersRetriever(downloadable));
            }
        }
    }

    // Tests give it retrievers that answer without querying BioMart
    MultipleFileEnsEMBLBioMartOtherIdentifierRetriever(
        DownloadInfo downloadInfo, List<EnsEMBLBioMartOtherIdentifiersRetriever> ensEMBLBioMartOtherIdentifiersRetrievers) {

        this.downloadInfo = downloadInfo;
        this.ensEMBLBioMartOtherIdentifiersRetrievers = ensEMBLBioMartOtherIdentifiersRetrievers;
    }

    // Every species is tried even when one fails, so one species' failure never keeps the others' files stale
    @Override
    public void downloadFiles() throws IOException {
        DownloadFailures downloadFailures = new DownloadFailures();
        for (EnsEMBLBioMartOtherIdentifiersRetriever ensEMBLBioMartOtherIdentifiersRetriever :
            this.ensEMBLBioMartOtherIdentifiersRetrievers) {

            downloadFailures.run(
                ensEMBLBioMartOtherIdentifiersRetriever.getFilePath().getFileName().toString(),
                ensEMBLBioMartOtherIdentifiersRetriever::downloadFileIfNeeded
            );
        }
        downloadFailures.throwIfAny();
    }

    @Override
    public DownloadInfo getDownloadInfo() {
        return this.downloadInfo;
    }
}
