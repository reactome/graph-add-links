package org.reactome.utils.zinc;

import org.reactome.retrievers.SingleFileBasicFileRetriever;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Downloads a ZINC15 file and fails if ZINC15 returned its CAPTCHA page instead of the file.
 * The CAPTCHA page is deleted so that a later run downloads the file again rather than reusing it.
 */
public class ZincSingleFileRetriever extends SingleFileBasicFileRetriever {

    public ZincSingleFileRetriever(String resourceName) {
        super(resourceName);
    }

    @Override
    public void downloadFiles() throws IOException {
        super.downloadFiles();

        Path localFilePath = getDownloadInfo().getDownloadables().get(0).getLocalFilePath();
        if (Files.exists(localFilePath) && ZincCaptchaDetector.isCaptchaPage(localFilePath)) {
            Files.delete(localFilePath);
            throw ZincCaptchaDetector.captchaException(localFilePath.getFileName().toString());
        }
    }
}
