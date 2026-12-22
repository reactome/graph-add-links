package org.reactome.retrievers;

import org.reactome.DownloadInfo;

import java.io.IOException;
import java.net.HttpURLConnection;

/**
 * @author Joel Weiser (joel.weiser@oicr.on.ca)
 *         Created 4/5/2022
 */
public abstract class AuthenticationBasicFileRetriever extends BasicFileRetriever {

    public AuthenticationBasicFileRetriever(DownloadInfo.Downloadable downloadable) {
        super(downloadable);
    }

    @Override
    public void downloadFile() throws IOException {
        HttpURLConnection httpURLConnection = (HttpURLConnection) getResourceFileRemoteURL().openConnection();
        httpURLConnection.addRequestProperty("User-Agent", "Mozilla/4.0");

        httpURLConnection.setRequestProperty("Authorization", getAuthorizationHeaderValue());

        httpURLConnection.setConnectTimeout(twoMinutes());
        httpURLConnection.setReadTimeout(twoMinutes());

        try {
            writeLocalFile(outputStream -> transferResponseBody(httpURLConnection, outputStream));
        } finally {
            httpURLConnection.disconnect();
        }
    }

    protected abstract String getUserName();

    protected abstract String getPassword();

    protected String getAuthorizationHeaderValue() {
        String authString = getUserName() + ":" + getPassword();
        String encodedAuthString = java.util.Base64.getEncoder().encodeToString(authString.getBytes());

        return "Basic " + encodedAuthString;
    }
}