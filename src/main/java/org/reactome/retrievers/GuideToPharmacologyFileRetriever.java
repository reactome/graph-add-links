package org.reactome.retrievers;

import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import org.reactome.DownloadInfo;
import org.reactome.utils.ConfigParser;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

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
 * Reactome reads from it.  Any previously downloaded copy is removed before downloading, so a failed download
 * never leaves an older release's file to be inserted.
 */
public class GuideToPharmacologyFileRetriever extends BasicFileRetriever {
    public static final String API_KEY_CONFIG_PROPERTY = "gtpApiKey";
    static final String API_KEY_HEADER = "GTP-API-Key";
    private static final String GTP_HOST = "www.guidetopharmacology.org";
    private static final String VERSION_LINE_MARKER = "GtoPdb Version";
    private static final int MAXIMUM_FILE_AGE_IN_DAYS = 2;

    // GTPLigands and PharmacoDB both download to gtp-ligands.csv, in parallel: one lock per local file
    private static final ConcurrentMap<Path, Object> LOCAL_FILE_LOCKS = new ConcurrentHashMap<>();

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
     * Checks and downloads under a lock for the local file, so a retriever that finds the file just downloaded by
     * another (fresh and valid) leaves it alone, rather than deleting it and possibly failing its own download.
     */
    @Override
    public void downloadFileIfNeeded() throws IOException {
        Path lockKey = getLocalFilePath().toAbsolutePath().normalize();
        synchronized (LOCAL_FILE_LOCKS.computeIfAbsent(lockKey, key -> new Object())) {
            if (shouldDownloadFile()) {
                downloadFile();
            }
        }
    }

    @Override
    protected boolean shouldDownloadFile() {
        Path localFilePath = getLocalFilePath();
        return !isExpectedCSVFile(localFilePath) || isOlderThanMaximumAge(localFilePath);
    }

    private boolean isOlderThanMaximumAge(Path filePath) {
        try {
            Instant lastModifiedTime = Files.getLastModifiedTime(filePath).toInstant();
            return Duration.between(lastModifiedTime, Instant.now()).toDays() > MAXIMUM_FILE_AGE_IN_DAYS;
        } catch (IOException e) {
            return true;
        }
    }

    @Override
    public void downloadFile() throws IOException {
        Path localFilePath = getLocalFilePath();
        Files.createDirectories(localFilePath.toAbsolutePath().getParent());
        // Only reached for a missing, invalid or stale file: remove it first, so if this download fails,
        // nothing stale is left to be inserted
        Files.deleteIfExists(localFilePath);

        String apiKey = getApiKey();
        // A unique temporary file: GTPLigands and PharmacoDB both download to gtp-ligands.csv, in parallel
        Path partialFilePath = Files.createTempFile(
            localFilePath.toAbsolutePath().getParent(), localFilePath.getFileName() + ".", ".part"
        );
        try {
            downloadTo(partialFilePath, apiKey);
            if (!isExpectedCSVFile(partialFilePath)) {
                throw new IOException("Downloaded " + getDownloadable().getRemoteFileName() +
                    " from Guide to Pharmacology is not a CSV file with the columns " + getRequiredColumns());
            }
            Files.move(partialFilePath, localFilePath,
                StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(partialFilePath);
        }
    }

    private void downloadTo(Path filePath, String apiKey) throws IOException {
        URL remoteURL = getResourceFileRemoteURL();
        HttpURLConnection httpURLConnection = (HttpURLConnection) remoteURL.openConnection();
        // A bad key is redirected to the login page, which must not be followed and saved as the CSV file
        httpURLConnection.setInstanceFollowRedirects(false);
        httpURLConnection.addRequestProperty("Accept", "text/csv,text/plain,*/*");
        httpURLConnection.addRequestProperty("User-Agent", "Mozilla/5.0");
        httpURLConnection.setRequestProperty(API_KEY_HEADER, apiKey);

        httpURLConnection.setConnectTimeout(twoMinutes());
        httpURLConnection.setReadTimeout(twoMinutes());

        try {
            int responseCode = httpURLConnection.getResponseCode();
            if (responseCode != HttpURLConnection.HTTP_OK) {
                String location = httpURLConnection.getHeaderField("Location");
                throw new IOException("Unable to download " + getDownloadable().getRemoteFileName() +
                    " from Guide to Pharmacology (HTTP " + responseCode + " " +
                    httpURLConnection.getResponseMessage() +
                    (location != null ? ", redirected to " + location : "") + "). Check the '" +
                    API_KEY_CONFIG_PROPERTY + "' value in the configuration file.");
            }

            String contentType = httpURLConnection.getContentType();
            if (contentType != null && contentType.toLowerCase().contains("html")) {
                throw new IOException("Unable to download " + getDownloadable().getRemoteFileName() +
                    " from Guide to Pharmacology: received " + contentType + " instead of a CSV file. Check the '" +
                    API_KEY_CONFIG_PROPERTY + "' value in the configuration file.");
            }

            try (InputStream inputStream = httpURLConnection.getInputStream()) {
                Files.copy(inputStream, filePath, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            httpURLConnection.disconnect();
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
            String headerLine = reader.readLine();
            if (headerLine != null && headerLine.contains(VERSION_LINE_MARKER)) {
                headerLine = reader.readLine();
            }
            if (headerLine == null) {
                return false;
            }

            List<String> columns = getColumns(headerLine.replace("\uFEFF", ""));
            return !columns.isEmpty() && !columns.get(0).trim().startsWith("<") &&
                columns.containsAll(getRequiredColumns());
        } catch (IOException | RuntimeException e) {
            return false;
        }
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

    protected Path getLocalFilePath() {
        return getDownloadable().getLocalFilePath();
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
