package org.reactome.resource.otheridentifiers;

import org.reactome.DownloadInfo;
import org.reactome.resource.otheridentifiers.helpers.MultipleFileEnsEMBLBioMartOtherIdentifierRetriever;
import org.reactome.retrievers.DownloadFailures;
import org.reactome.retrievers.MultipleFileEnsEMBLBioMartUniProtRetriever;
import org.reactome.retrievers.Retriever;

import java.io.IOException;

/**
 * @author Joel Weiser (joel.weiser@oicr.on.ca)
 * Created 7/11/2024
 */
public class OtherIdentifiersFileRetriever implements Retriever {
    private DownloadInfo downloadInfo;

    private Retriever multipleFileEnsEMBLBioMartUniProtRetriever;
    private Retriever multipleFileEnsEMBLBioMartOtherIdentifierRetriever;

    public OtherIdentifiersFileRetriever() {
        final String resourceName = "OtherIdentifiers";
        this.downloadInfo = new DownloadInfo(resourceName);
        this.multipleFileEnsEMBLBioMartUniProtRetriever =
            new MultipleFileEnsEMBLBioMartUniProtRetriever(resourceName);
        this.multipleFileEnsEMBLBioMartOtherIdentifierRetriever =
            new MultipleFileEnsEMBLBioMartOtherIdentifierRetriever(resourceName);
    }

    // Tests give it retrievers that answer without querying BioMart
    OtherIdentifiersFileRetriever(DownloadInfo downloadInfo, Retriever multipleFileEnsEMBLBioMartUniProtRetriever,
                                  Retriever multipleFileEnsEMBLBioMartOtherIdentifierRetriever) {
        this.downloadInfo = downloadInfo;
        this.multipleFileEnsEMBLBioMartUniProtRetriever = multipleFileEnsEMBLBioMartUniProtRetriever;
        this.multipleFileEnsEMBLBioMartOtherIdentifierRetriever = multipleFileEnsEMBLBioMartOtherIdentifierRetriever;
    }

    // The other identifier files are downloaded even when a UniProt file fails, and the reverse
    @Override
    public void downloadFiles() throws IOException {
        DownloadFailures downloadFailures = new DownloadFailures();
        downloadFailures.run("EnsEMBL BioMart UniProt files",
            this.multipleFileEnsEMBLBioMartUniProtRetriever::downloadFiles);
        downloadFailures.run("EnsEMBL BioMart other identifier files",
            this.multipleFileEnsEMBLBioMartOtherIdentifierRetriever::downloadFiles);
        downloadFailures.throwIfAny();
    }

    @Override
    public DownloadInfo getDownloadInfo() {
        return this.downloadInfo;
    }
}
