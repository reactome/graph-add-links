package org.reactome.resource.cosmic;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.json.JSONException;
import org.json.JSONObject;
import org.reactome.DownloadInfo;
import org.reactome.retrievers.AuthenticationBasicFileRetriever;
import org.reactome.retrievers.Retriever;
import org.reactome.utils.ConfigParser;

import java.io.BufferedReader;
import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.MalformedURLException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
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

    /**
     * Reads the signed download URL from the COSMIC scripted download endpoint's reply,
     * which is JSON such as {"url": "&lt;signed download URL&gt;"}.
     *
     * @param response Body of the scripted download endpoint's reply
     * @return The signed download URL
     * @throws IllegalStateException if the reply is not JSON with a "url" string holding an https URL; the
     * message leaves out the reply and the "url" value, which could hold a signed URL
     */
    static URL getSignedDownloadURL(String response) {
        String signedURL;
        try {
            signedURL = new JSONObject(response).getString("url");
        } catch (JSONException e) {
            throw new IllegalStateException(
                "The COSMIC scripted download endpoint did not answer with JSON holding a \"url\"");
        }

        URL url;
        try {
            url = new URL(signedURL);
        } catch (MalformedURLException e) {
            // MalformedURLException's message holds the value, so it is not passed on
            throw new IllegalStateException(
                "The \"url\" from the COSMIC scripted download endpoint is not a valid URL");
        }
        if (!"https".equals(url.getProtocol())) {
            throw new IllegalStateException(
                "The \"url\" from the COSMIC scripted download endpoint is not an https URL");
        }
        return url;
    }

    static class COSMICAuthenticationFileRetriever extends AuthenticationBasicFileRetriever {

        COSMICAuthenticationFileRetriever(DownloadInfo.Downloadable downloadable) {
            super(downloadable);
        }

        @Override
        public void downloadFile() throws IOException {
            downloadFromSignedURL(getURLForQuery());
        }

        /**
         * Downloads the COSMIC file from the signed URL the scripted download endpoint gave.
         *
         * @param signedURL Time-limited URL whose query string grants access to the file
         * @throws IOException if the download fails. When the request or response fails, the message gives only
         * the HTTP status and the type of the original exception, which is not kept: the JDK's messages for an
         * error status, and transferResponseBody's for a truncated body, include the signed URL, and Main logs
         * the message. Errors writing the local file are thrown unchanged; they name local paths, not the URL.
         */
        void downloadFromSignedURL(URL signedURL) throws IOException {
            HttpURLConnection httpURLConnection = getHttpURLConnection(signedURL);
            try {
                writeLocalFile(outputStream -> {
                    LocalFileOutputStream localFileOutputStream = new LocalFileOutputStream(outputStream);
                    try {
                        transferResponseBody(httpURLConnection, localFileOutputStream);
                    } catch (LocalFileWriteException e) {
                        e.throwLocalFileError();
                    } catch (IOException | RuntimeException e) {
                        throw signedDownloadFailure(httpURLConnection, e);
                    }
                });
            } finally {
                httpURLConnection.disconnect();
            }
        }

        private IOException signedDownloadFailure(HttpURLConnection httpURLConnection, Exception e) {
            String status;
            try {
                // The status of a response already received; a connection that never got one throws again
                int responseCode = httpURLConnection.getResponseCode();
                status = responseCode < 0 ? "no valid HTTP response" : "HTTP status " + responseCode;
            } catch (IOException | RuntimeException noResponse) {
                // A connection that failed with a RuntimeException throws one again here, wrapping the first,
                // whose message can hold the signed URL
                status = "no HTTP response";
            }
            // The original exception is not kept as the cause: its message holds the signed URL
            return new IOException("Downloading the COSMIC file from its signed URL failed (" + status + ", " +
                e.getClass().getSimpleName() + "); the signed URL is left out of this message");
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

            try (BufferedReader bufferedReader = new BufferedReader(
                     new InputStreamReader(httpURLConnection.getInputStream(), StandardCharsets.UTF_8))) {
                return getSignedDownloadURL(bufferedReader.lines().collect(Collectors.joining()));
            } finally {
                httpURLConnection.disconnect();
            }
        }

        /**
         * Marks errors writing the local file, so they are told apart from errors reading the response.
         */
        private static class LocalFileOutputStream extends FilterOutputStream {
            LocalFileOutputStream(OutputStream outputStream) {
                super(outputStream);
            }

            @Override
            public void write(int b) throws IOException {
                try {
                    out.write(b);
                } catch (IOException | RuntimeException e) {
                    throw new LocalFileWriteException(e);
                }
            }

            @Override
            public void write(byte[] b, int off, int len) throws IOException {
                try {
                    out.write(b, off, len);
                } catch (IOException | RuntimeException e) {
                    throw new LocalFileWriteException(e);
                }
            }

            @Override
            public void flush() throws IOException {
                try {
                    out.flush();
                } catch (IOException | RuntimeException e) {
                    throw new LocalFileWriteException(e);
                }
            }
        }

        private static class LocalFileWriteException extends IOException {
            private final Exception localFileError;

            LocalFileWriteException(Exception localFileError) {
                super(localFileError.getMessage());
                this.localFileError = localFileError;
            }

            /**
             * Throws the error from writing the local file, as it was thrown.
             */
            void throwLocalFileError() throws IOException {
                if (this.localFileError instanceof IOException) {
                    throw (IOException) this.localFileError;
                }
                throw (RuntimeException) this.localFileError;
            }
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
