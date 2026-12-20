package org.reactome.retrievers;

import org.reactome.DownloadInfo;
import org.reactome.utils.ConfigParser;

import java.io.FileOutputStream;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.channels.Channels;
import java.nio.channels.ReadableByteChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * Retrieves files from the Guide to Pharmacology downloads endpoint
 * (https://www.guidetopharmacology.org/gtopdb-downloads), which requires an API key sent in the "GTP-API-Key"
 * request header and selects the file to download with the "file" query parameter
 * (e.g. https://www.guidetopharmacology.org/gtopdb-downloads?file=ligand_id_mapping.csv).
 *
 * The API key is read from the "gtpApiKey" property of the configuration file.
 */
public class GuideToPharmacologyFileRetriever extends BasicFileRetriever {
    public static final String API_KEY_CONFIG_PROPERTY = "gtpApiKey";
    static final String API_KEY_HEADER = "GTP-API-Key";
    private static final String GTP_HOST = "www.guidetopharmacology.org";

    public GuideToPharmacologyFileRetriever(DownloadInfo.Downloadable downloadable) {
        super(downloadable);
    }

    public static boolean isGuideToPharmacologyDownload(DownloadInfo.Downloadable downloadable) {
        return downloadable.getBaseRemoteURL() != null &&
            GTP_HOST.equalsIgnoreCase(downloadable.getBaseRemoteURL().getHost());
    }

    @Override
    public void downloadFile() throws IOException {
        Files.createDirectories(ConfigParser.getDownloadDirectoryPath());

        HttpURLConnection httpURLConnection = (HttpURLConnection) getResourceFileRemoteURL().openConnection();
        httpURLConnection.addRequestProperty("Accept", "text/csv,text/plain,*/*");
        httpURLConnection.addRequestProperty("User-Agent", "Mozilla/5.0");
        httpURLConnection.setRequestProperty(API_KEY_HEADER, getApiKey());

        httpURLConnection.setConnectTimeout(twoMinutes());
        httpURLConnection.setReadTimeout(twoMinutes());

        try {
            int responseCode = httpURLConnection.getResponseCode();
            if (responseCode != HttpURLConnection.HTTP_OK) {
                throw new IOException("Unable to download " + getDownloadable().getRemoteFileName() +
                    " from Guide to Pharmacology (HTTP " + responseCode + " " +
                    httpURLConnection.getResponseMessage() + "). Check the '" + API_KEY_CONFIG_PROPERTY +
                    "' value in the configuration file.");
            }

            try (ReadableByteChannel remoteFileByteChannel = Channels.newChannel(httpURLConnection.getInputStream());
                 FileOutputStream localFileOutputStream =
                     new FileOutputStream(getDownloadable().getLocalFilePath().toFile())) {
                localFileOutputStream.getChannel().transferFrom(remoteFileByteChannel, 0, Long.MAX_VALUE);
            }
        } finally {
            httpURLConnection.disconnect();
        }
    }

    @Override
    protected URL getResourceFileRemoteURL() throws IOException {
        String encodedFileName =
            URLEncoder.encode(getDownloadable().getRemoteFileName(), StandardCharsets.UTF_8.name());
        return new URL(getDownloadable().getBaseRemoteURL().toString() + "?file=" + encodedFileName);
    }

    String getApiKey() {
        String apiKey = ConfigParser.getConfigProperty(API_KEY_CONFIG_PROPERTY);
        if (apiKey == null || apiKey.trim().isEmpty()) {
            throw new IllegalStateException("No Guide to Pharmacology API key found: set the '" +
                API_KEY_CONFIG_PROPERTY + "' property in the configuration file.");
        }
        return apiKey.trim();
    }
}
