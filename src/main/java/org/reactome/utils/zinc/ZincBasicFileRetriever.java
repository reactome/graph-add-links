package org.reactome.utils.zinc;

import org.reactome.DownloadInfo;
import org.reactome.retrievers.BasicFileRetriever;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.file.Files;

/**
 * Downloads a file from ZINC15 and keeps it only if it is the expected file.
 *
 * ZINC15 answers requests with a redirect to its CAPTCHA page (/captcha/?next=...). Redirects are therefore not
 * followed, and the download is refused unless the answer is a 200, is not HTML, and starts with the first line
 * of the expected file format. The body is checked before it is written through BasicFileRetriever's
 * writeLocalFile, so a refused download leaves a previous file in the expected format as it was. A previous file
 * that is not in the expected format (e.g. a CAPTCHA page saved before this check existed) is removed first.
 *
 * All of this runs inside SingleRetriever.downloadFileIfNeeded, which holds the lock for the local file: the
 * resources that share zinc_uniprot_ortholog.csv never see it half checked.
 */
public class ZincBasicFileRetriever extends BasicFileRetriever {
    private final ZincFileFormat fileFormat;

    public ZincBasicFileRetriever(DownloadInfo.Downloadable downloadable, ZincFileFormat fileFormat) {
        super(downloadable);
        this.fileFormat = fileFormat;
    }

    /**
     * A local file that is not in the expected format (e.g. a CAPTCHA page saved before this check existed) is
     * downloaded again even if it is recent.
     */
    @Override
    protected boolean shouldDownloadFile() {
        return super.shouldDownloadFile() || !this.fileFormat.matches(getDownloadable().getLocalFilePath());
    }

    @Override
    public void downloadFile() throws IOException {
        // Only reached for a missing, old or invalid file. An invalid one (an error page) is never worth keeping:
        // remove it so it cannot be processed if this download fails too. A valid old file is kept.
        if (!this.fileFormat.matches(getDownloadable().getLocalFilePath())) {
            Files.deleteIfExists(getDownloadable().getLocalFilePath());
        }

        HttpURLConnection httpURLConnection = (HttpURLConnection) getResourceFileRemoteURL().openConnection();
        httpURLConnection.setInstanceFollowRedirects(false);
        httpURLConnection.addRequestProperty("Accept", "text/csv,text/plain,*/*");
        httpURLConnection.addRequestProperty("User-Agent", "Mozilla/5.0");
        httpURLConnection.setConnectTimeout(twoMinutes());
        httpURLConnection.setReadTimeout(twoMinutes());

        try {
            checkResponse(httpURLConnection);

            // orthologs.csv is about 100 KB: read the whole body, check it, and only then write it.
            // transferResponseBody fails on a body cut short only when the server sent a Content-Length
            ByteArrayOutputStream responseBody = new ByteArrayOutputStream();
            transferResponseBody(httpURLConnection, responseBody);
            byte[] content = responseBody.toByteArray();
            if (!this.fileFormat.matches(content)) {
                throw new IOException("Refusing download of " + getDownloadName() + ": it is not a file with " +
                    this.fileFormat.getDescription());
            }

            writeLocalFile(outputStream -> outputStream.write(content));
        } finally {
            httpURLConnection.disconnect();
        }
    }

    private void checkResponse(HttpURLConnection httpURLConnection) throws IOException {
        int responseCode = httpURLConnection.getResponseCode();
        if (responseCode != HttpURLConnection.HTTP_OK) {
            throw new IOException("Refusing download of " + getDownloadName() + ": HTTP " + responseCode +
                describeRedirect(httpURLConnection) + explainCaptchaRedirect(httpURLConnection));
        }

        String contentType = httpURLConnection.getContentType();
        if (contentType != null && contentType.toLowerCase().contains("html")) {
            throw new IOException("Refusing download of " + getDownloadName() + ": received " + contentType +
                " (an error or CAPTCHA page) instead of the file");
        }
    }

    private String getDownloadName() {
        return getDownloadable().getLocalFileName() + " from ZINC15";
    }

    /**
     * Explains a redirect to ZINC15's CAPTCHA page; empty for any other answer.
     */
    static String explainCaptchaRedirect(HttpURLConnection httpURLConnection) {
        String location = httpURLConnection.getHeaderField("Location");
        return location != null && location.contains("/captcha") ?
            ". ZINC15 redirects requests to a CAPTCHA page, which cannot be passed automatically" : "";
    }

    /**
     * Names the host and path a redirect leads to, without its query string.
     */
    static String describeRedirect(HttpURLConnection httpURLConnection) {
        String location = httpURLConnection.getHeaderField("Location");
        if (location == null) {
            return "";
        }
        try {
            URL target = new URL(httpURLConnection.getURL(), location);
            return " (redirected to " + target.getHost() + target.getPath() + ")";
        } catch (IOException e) {
            return " (redirected)";
        }
    }
}
