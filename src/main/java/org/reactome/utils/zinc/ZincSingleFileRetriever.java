package org.reactome.utils.zinc;

import org.reactome.DownloadInfo;
import org.reactome.retrievers.Retriever;

import java.io.IOException;

/**
 * Retriever for a ZINC resource that downloads one file from ZINC15: see ZincBasicFileRetriever for the checks
 * the download must pass.
 */
public class ZincSingleFileRetriever implements Retriever {
    private final DownloadInfo downloadInfo;
    private final ZincFileFormat fileFormat;
    private final ZincBasicFileRetriever zincBasicFileRetriever;

    public ZincSingleFileRetriever(String resourceName, ZincFileFormat fileFormat) {
        this.downloadInfo = new DownloadInfo(resourceName);
        this.fileFormat = fileFormat;
        this.zincBasicFileRetriever =
            new ZincBasicFileRetriever(getDownloadInfo().getDownloadables().get(0), fileFormat);
    }

    @Override
    public void downloadFiles() throws IOException {
        this.zincBasicFileRetriever.downloadFileIfNeeded();
    }

    ZincFileFormat getFileFormat() {
        return this.fileFormat;
    }

    @Override
    public DownloadInfo getDownloadInfo() {
        return this.downloadInfo;
    }
}
