package org.reactome.resource.flybase;

import org.reactome.DownloadInfo;
import org.reactome.retrievers.BasicFileRetriever;
import org.reactome.retrievers.Retriever;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.MalformedURLException;
import java.net.URL;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * @author Joel Weiser (joel.weiser@oicr.on.ca)
 *         Created 11/17/2023
 */
public class FlyBaseFileRetriever implements Retriever {
    private DownloadInfo downloadInfo;
    private BasicFileRetriever basicFileRetriever;

    public FlyBaseFileRetriever() {
        this.downloadInfo = new DownloadInfo("FlyBase");
        this.basicFileRetriever = new RegexNameBasicFileRetriever(getDownloadInfo().getDownloadables().get(0));
    }

    @Override
    public void downloadFiles() throws IOException {
        this.basicFileRetriever.downloadFileIfNeeded();
    }

    @Override
    public DownloadInfo getDownloadInfo() {
        return this.downloadInfo;
    }

    /**
     * Finds the first file name matching fileNamePattern in the base URL's directory listing and returns the URL
     * to download it from, under the release directory the file name names (see getReleaseBaseURL).
     */
    static URL getRemoteFileURL(String baseURL, String fileNamePattern, String baseRemoteHTML)
        throws MalformedURLException {
        Pattern fileURLPattern = Pattern.compile("(" + fileNamePattern + ")");
        Matcher fileURLMatcher = fileURLPattern.matcher(baseRemoteHTML);
        if (!fileURLMatcher.find()) {
            throw new IllegalStateException("Can not find pattern " + fileURLPattern + " in " + baseURL + " HTML");
        }

        String remoteFileName = fileURLMatcher.group(1);
        return new URL(getReleaseBaseURL(baseURL, remoteFileName).concat(remoteFileName));
    }

    /**
     * FlyBase's "releases/current/" listing shows release-versioned file names (e.g.
     * fbgn_NAseq_Uniprot_fb_2026_03.tsv.gz) that are not actually served from "current/" (404), only from
     * the matching release directory (e.g. "releases/FB2026_03/").  Resolve "current" to that directory.
     */
    static String getReleaseBaseURL(String baseURL, String remoteFileName) {
        Matcher releaseMatcher = Pattern.compile("_fb_(\\d{4}_\\d{2})\\.").matcher(remoteFileName);
        if (!releaseMatcher.find() || !baseURL.contains("/current/")) {
            return baseURL;
        }
        return baseURL.replace("/current/", "/FB" + releaseMatcher.group(1) + "/");
    }

    private static class RegexNameBasicFileRetriever extends BasicFileRetriever {

        public RegexNameBasicFileRetriever(DownloadInfo.Downloadable downloadable) {
            super(downloadable);
        }

        @Override
        public URL getResourceFileRemoteURL() throws IOException {
            return getRemoteFileURL(
                getDownloadable().getBaseRemoteURL().toString(),
                getDownloadable().getRemoteFileName(),
                getBaseRemoteHTML()
            );
        }

        private String getBaseRemoteHTML() throws IOException {
            try (InputStream baseRemoteURLInputStream = getDownloadable().getBaseRemoteURL().openStream()) {
                BufferedReader baseRemoteURLBufferedReader =
                    new BufferedReader(new InputStreamReader(baseRemoteURLInputStream));
                return baseRemoteURLBufferedReader.lines().collect(Collectors.joining(System.lineSeparator()));
            }
        }
    }
}
