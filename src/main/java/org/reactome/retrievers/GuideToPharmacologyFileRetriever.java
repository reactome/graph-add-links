package org.reactome.retrievers;

import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import org.reactome.DownloadInfo;
import org.reactome.utils.ConfigParser;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Retrieves files from the Guide to Pharmacology downloads endpoint
 * (https://www.guidetopharmacology.org/gtopdb-downloads), which requires an API key sent in the "GTP-API-Key"
 * request header and selects the file to download with the "file" query parameter
 * (e.g. https://www.guidetopharmacology.org/gtopdb-downloads?file=ligand_id_mapping.csv).
 *
 * The API key is read from the "gtpApiKey" property of the configuration file.
 *
 * A missing, wrong or expired key is answered with a redirect to the site's login page rather than an error
 * status, so redirects are not followed, and a download is only kept if it is a CSV file with the columns
 * Reactome reads from it.  A missing, invalid or stale local file is removed before downloading, so a failed
 * download never leaves an older release's file to be inserted.
 *
 * GTPLigands and PharmacoDB both download to gtp-ligands.csv in parallel: SingleRetriever's per-file lock makes the
 * second one find the file the first just downloaded and leave it alone, and the file is written through
 * BasicFileRetriever's writeLocalFile.
 */
public class GuideToPharmacologyFileRetriever extends BasicFileRetriever {
    public static final String API_KEY_CONFIG_PROPERTY = "gtpApiKey";
    static final String API_KEY_HEADER = "GTP-API-Key";
    private static final String GTP_HOST = "www.guidetopharmacology.org";
    private static final String VERSION_LINE_MARKER = "GtoPdb Version";

    private static final Map<String, List<String>> REQUIRED_COLUMNS_BY_FILE_NAME;
    static {
        Map<String, List<String>> requiredColumns = new HashMap<>();
        requiredColumns.put("ligand_id_mapping.csv", Arrays.asList("Ligand id", "Chebi ID", "PubChem CID"));
        requiredColumns.put("targets_and_families.csv", Arrays.asList("Target id", "Human SwissProt"));
        REQUIRED_COLUMNS_BY_FILE_NAME = Collections.unmodifiableMap(requiredColumns);
    }

    public GuideToPharmacologyFileRetriever(DownloadInfo.Downloadable downloadable) {
        super(downloadable);
    }

    public static boolean isGuideToPharmacologyDownload(DownloadInfo.Downloadable downloadable) {
        return downloadable.getBaseRemoteURL() != null &&
            GTP_HOST.equalsIgnoreCase(downloadable.getBaseRemoteURL().getHost());
    }

    /**
     * Called by SingleRetriever.downloadFileIfNeeded while holding the lock for the local file: a missing, empty,
     * old or invalid (e.g. a saved login page) file is downloaded again; a fresh, valid one is left alone.
     */
    @Override
    protected boolean shouldDownloadFile() {
        return super.shouldDownloadFile() || !isExpectedCSVFile(getDownloadable().getLocalFilePath());
    }

    @Override
    public void downloadFile() throws IOException {
        // Only reached for a missing, invalid or stale file: remove it first, so if this download fails,
        // nothing stale is left to be inserted
        Files.deleteIfExists(getDownloadable().getLocalFilePath());

        String apiKey = getApiKey();
        HttpURLConnection httpURLConnection = (HttpURLConnection) getResourceFileRemoteURL().openConnection();
        // A bad key is redirected to the login page, which must not be followed and saved as the CSV file
        httpURLConnection.setInstanceFollowRedirects(false);
        httpURLConnection.addRequestProperty("Accept", "text/csv,text/plain,*/*");
        httpURLConnection.addRequestProperty("User-Agent", "Mozilla/5.0");
        httpURLConnection.setRequestProperty(API_KEY_HEADER, apiKey);

        httpURLConnection.setConnectTimeout(twoMinutes());
        httpURLConnection.setReadTimeout(twoMinutes());

        try {
            checkResponse(httpURLConnection);

            // The files are a few megabytes: read the whole body (failing if it is cut off), check it, and only
            // then write it, so a file that is not the expected CSV is never moved into place
            ByteArrayOutputStream responseBody = new ByteArrayOutputStream();
            transferResponseBody(httpURLConnection, responseBody);
            byte[] content = responseBody.toByteArray();
            if (!isExpectedCSV(content)) {
                throw new IOException("Downloaded " + getDownloadable().getRemoteFileName() +
                    " from Guide to Pharmacology is not a CSV file with the columns " + getRequiredColumns());
            }

            writeLocalFile(outputStream -> outputStream.write(content));
        } finally {
            httpURLConnection.disconnect();
        }
    }

    private void checkResponse(HttpURLConnection httpURLConnection) throws IOException {
        int responseCode = httpURLConnection.getResponseCode();
        if (responseCode != HttpURLConnection.HTTP_OK) {
            String location = httpURLConnection.getHeaderField("Location");
            throw new IOException("Unable to download " + getDownloadable().getRemoteFileName() +
                " from Guide to Pharmacology (HTTP " + responseCode + " " + httpURLConnection.getResponseMessage() +
                (location != null ? ", redirected to " + location : "") + "). Check the '" +
                API_KEY_CONFIG_PROPERTY + "' value in the configuration file.");
        }

        String contentType = httpURLConnection.getContentType();
        if (contentType != null && contentType.toLowerCase().contains("html")) {
            throw new IOException("Unable to download " + getDownloadable().getRemoteFileName() +
                " from Guide to Pharmacology: received " + contentType + " instead of a CSV file. Check the '" +
                API_KEY_CONFIG_PROPERTY + "' value in the configuration file.");
        }
    }

    /**
     * Checks that the file is a Guide to Pharmacology CSV file: an optional "GtoPdb Version" line followed by a
     * header row with every column Reactome reads from this file.
     */
    boolean isExpectedCSVFile(Path filePath) {
        if (!Files.isRegularFile(filePath)) {
            return false;
        }

        try (BufferedReader reader = Files.newBufferedReader(filePath, StandardCharsets.UTF_8)) {
            return isExpectedCSV(reader);
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    private boolean isExpectedCSV(byte[] content) {
        try (BufferedReader reader = new BufferedReader(
                 new InputStreamReader(new ByteArrayInputStream(content), StandardCharsets.UTF_8))) {
            return isExpectedCSV(reader);
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    private boolean isExpectedCSV(BufferedReader reader) throws IOException {
        String headerLine = reader.readLine();
        if (headerLine != null && headerLine.contains(VERSION_LINE_MARKER)) {
            headerLine = reader.readLine();
        }
        if (headerLine == null) {
            return false;
        }

        List<String> columns = getColumns(headerLine.replace("\uFEFF", ""));
        return !columns.isEmpty() && !columns.get(0).startsWith("<") && columns.containsAll(getRequiredColumns());
    }

    private List<String> getColumns(String headerLine) throws IOException {
        List<String> columns = new ArrayList<>();
        try (CSVParser parser = CSVParser.parse(headerLine, CSVFormat.DEFAULT)) {
            for (CSVRecord record : parser) {
                record.forEach(column -> columns.add(column.trim()));
                break;
            }
        }
        return columns;
    }

    private List<String> getRequiredColumns() {
        return REQUIRED_COLUMNS_BY_FILE_NAME.getOrDefault(
            getDownloadable().getRemoteFileName(), Collections.emptyList()
        );
    }

    @Override
    protected URL getResourceFileRemoteURL() throws IOException {
        String encodedFileName =
            URLEncoder.encode(getDownloadable().getRemoteFileName(), StandardCharsets.UTF_8.name());
        return new URL(getDownloadable().getBaseRemoteURL().toString() + "?file=" + encodedFileName);
    }

    protected String getApiKey() {
        String apiKey = ConfigParser.getConfigProperty(API_KEY_CONFIG_PROPERTY);
        if (apiKey == null || apiKey.trim().isEmpty()) {
            throw new IllegalStateException("No Guide to Pharmacology API key found: set the '" +
                API_KEY_CONFIG_PROPERTY + "' property in the configuration file.");
        }
        return apiKey.trim();
    }
}
