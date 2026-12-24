package org.reactome.resource.gtpligands;

import org.reactome.DownloadInfo;
import org.reactome.retrievers.GuideToPharmacologyFileRetriever;
import org.reactome.retrievers.Retriever;

import java.io.IOException;

/**
 * @author Joel Weiser (joel.weiser@oicr.on.ca)
 *         Created 11/20/2023
 */
public class GTPLigandsFileRetriever implements Retriever {
    private DownloadInfo downloadInfo;

    private GuideToPharmacologyFileRetriever guideToPharmacologyFileRetriever;

    public GTPLigandsFileRetriever() {
        this.downloadInfo = new DownloadInfo("GTPLigands");
        this.guideToPharmacologyFileRetriever =
            new GuideToPharmacologyFileRetriever(getDownloadInfo().getDownloadables().get(0));
    }

    @Override
    public void downloadFiles() throws IOException {
        this.guideToPharmacologyFileRetriever.downloadFileIfNeeded();
    }

    @Override
    public DownloadInfo getDownloadInfo() {
        return this.downloadInfo;
    }
}
