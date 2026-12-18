package org.reactome.resource.cosmic;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.json.JSONObject;
import org.reactome.DownloadInfo;
import org.reactome.retrievers.AuthenticationBasicFileRetriever;
import org.reactome.retrievers.Retriever;
import org.reactome.utils.ConfigParser;

import java.io.BufferedReader;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.channels.Channels;
import java.nio.channels.ReadableByteChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * @author Joel Weiser (joel.weiser@oicr.on.ca)
 *         Created 12/29/2023
 */
public class COSMICFileRetriever implements Retriever {
    private static final Logger logger = LogManager.getLogger();

    private DownloadInfo downloadInfo;

    private AuthenticationBasicFileRetriever cosmicAuthenticationFileRetriever;

    public COSMICFileRetriever() {
        this.downloadInfo = new DownloadInfo("COSMIC");
        this.cosmicAuthenticationFileRetriever =
            new COSMICAuthenticationFileRetriever(getDownloadInfo().getDownloadables().get(0));
    }

    @Override
    public void downloadFiles() throws IOException {
        this.cosmicAuthenticationFileRetriever.downloadFileIfNeeded();
    }

    @Override
    public DownloadInfo getDownloadInfo() {
        return this.downloadInfo;
    }

    /**
     * Finds the remote path of the newest release's file on the COSMIC download page.
     *
     * @param fileListHTML HTML of the COSMIC download page, which lists the path of every release's files
     * @param remoteFilePathPattern Pattern matching the wanted file's path, with the release number as group 1
     * @return Path of the matching file with the highest release number
     * @throws IllegalStateException if no file path on the page matches the pattern
     */
    static String getLatestRemoteFilePath(String fileListHTML, Pattern remoteFilePathPattern) {
        String latestRemoteFilePath = null;
        int latestRelease = -1;

        Matcher remoteFilePathMatcher = remoteFilePathPattern.matcher(fileListHTML);
        while (remoteFilePathMatcher.find()) {
            int release = Integer.parseInt(remoteFilePathMatcher.group(1));
            if (release > latestRelease) {
                latestRelease = release;
                latestRemoteFilePath = remoteFilePathMatcher.group();
            }
        }

        if (latestRemoteFilePath == null) {
            throw new IllegalStateException("No COSMIC file matching " + remoteFilePathPattern + " found");
        }
        return latestRemoteFilePath;
    }

    private class COSMICAuthenticationFileRetriever extends AuthenticationBasicFileRetriever {

        public COSMICAuthenticationFileRetriever(DownloadInfo.Downloadable downloadable) {
            super(downloadable);
        }

        @Override
        public void downloadFile() throws IOException {
            Files.createDirectories(ConfigParser.getDownloadDirectoryPath());

            HttpURLConnection httpURLConnection = getHttpURLConnection(getURLForQuery());

            ReadableByteChannel remoteFileByteChannel = Channels.newChannel(httpURLConnection.getInputStream());
            FileOutputStream localFileOutputStream = new FileOutputStream(getDownloadable().getLocalFilePath().toFile());

            localFileOutputStream.getChannel().transferFrom(remoteFileByteChannel, 0, Long.MAX_VALUE);

            httpURLConnection.disconnect();
        }

        /**
         * @return URL of the scripted download endpoint for the newest COSMIC release of the file
         */
        @Override
        protected URL getResourceFileRemoteURL() throws IOException {
            String latestRemoteFilePath = getLatestRemoteFilePath(
                getFileListHTML(), Pattern.compile(getDownloadable().getRemoteFileName())
            );
            logger.info("Latest COSMIC file is " + latestRemoteFilePath);

            return new URL(getDownloadable().getBaseRemoteURL().toString().concat(latestRemoteFilePath));
        }

        private String getFileListHTML() throws IOException {
            HttpURLConnection httpURLConnection = getHttpURLConnection(getDownloadable().getFileListURL());
            try (BufferedReader bufferedReader = new BufferedReader(
                     new InputStreamReader(httpURLConnection.getInputStream(), StandardCharsets.UTF_8))) {
                return bufferedReader.lines().collect(Collectors.joining(System.lineSeparator()));
            } finally {
                httpURLConnection.disconnect();
            }
        }

        private URL getURLForQuery() throws IOException {
            HttpURLConnection httpURLConnection = getHttpURLConnection(getResourceFileRemoteURL());
            httpURLConnection.setRequestProperty("Authorization", getAuthorizationHeaderValue());

            // The scripted download endpoint answers with JSON such as {"url": "<signed download URL>"}
            BufferedReader bufferedReader = new BufferedReader(new InputStreamReader(httpURLConnection.getInputStream()));
            String response = bufferedReader.lines().collect(Collectors.joining());

            httpURLConnection.disconnect();

            return new URL(new JSONObject(response).getString("url"));
        }

        @Override
        protected String getUserName() {
            return ConfigParser.getConfigProperty("cosmicUser");
        }

        @Override
        protected String getPassword() {
            return ConfigParser.getConfigProperty("cosmicPassword");
        }

        private HttpURLConnection getHttpURLConnection(URL url) throws IOException {
            HttpURLConnection httpURLConnection = (HttpURLConnection) url.openConnection();
            httpURLConnection.addRequestProperty("User-Agent", "Mozilla/4.0");

            httpURLConnection.setConnectTimeout(twoMinutes());
            httpURLConnection.setReadTimeout(twoMinutes());

            return httpURLConnection;
        }
    }
}
