package org.reactome.utils.zinc;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.reactome.utils.ResourceJSONParser;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

import static org.reactome.utils.UniProtUtils.isValidUniProtId;

/**
 * @author Joel Weiser (joel.weiser@oicr.on.ca)
 *         Created 1/31/2024
 */
public class ZincFileProcessorHelper {
    private static final Logger logger = LogManager.getLogger();

    private static final int ZINC_IDENTIFIER_INDEX = 0;
    private static final int UNIPROT_IDENTIFIER_INDEX = 2;
    private static final int ONE_MINUTE_IN_MILLISECONDS = 60 * 1000;

    // Every per-ortholog listing has a zinc_id column (e.g. "zinc_id,smiles" for substances,
    // "gene_name,zinc_id,pvalue,maxtc" for predictions)
    private static final String LISTING_ZINC_ID_COLUMN = "zinc_id";

    private String zincReferenceName;
    private Map<String, Set<String>> uniProtToResourceIdentifiers;
    private Path filePath;
    private String accessURLTemplate;

    private ZincFileProcessorHelper(String zincReferenceName, Path filePath) {
        this.zincReferenceName = zincReferenceName;
        this.filePath = filePath;
    }

    /**
     * For tests: checks listings at accessURLTemplate (with ###ID### for the ortholog name) instead of the
     * resource's configured accessURL.
     */
    ZincFileProcessorHelper(String zincReferenceName, Path filePath, String accessURLTemplate) {
        this(zincReferenceName, filePath);
        this.accessURLTemplate = accessURLTemplate;
    }

    public static ZincFileProcessorHelper get(String zincReferenceName, Path filePath) {
        return new ZincFileProcessorHelper(zincReferenceName, filePath);
    }

    public Map<String, Set<String>> getSourceToResourceIdentifiers() throws IOException {
        if (uniProtToResourceIdentifiers == null || uniProtToResourceIdentifiers.isEmpty()) {
            ZincFileFormat.ORTHOLOGS_CSV.checkFile(getFilePath());

            this.uniProtToResourceIdentifiers = new HashMap<>();

            Files.lines(getFilePath(), StandardCharsets.ISO_8859_1).skip(1).forEach(line -> {
                String[] lineColumns = line.split(",");
                String zincId = lineColumns[ZINC_IDENTIFIER_INDEX];
                String uniprotId = lineColumns.length > UNIPROT_IDENTIFIER_INDEX ?
                    lineColumns[UNIPROT_IDENTIFIER_INDEX] : "";

                if (!uniprotId.isEmpty() && isValidUniProtId(uniprotId) && zincURLHasContent(zincId)) {
                    this.uniProtToResourceIdentifiers
                        .computeIfAbsent(uniprotId, k -> new HashSet<>())
                        .add(zincId);
                }
            });
        }

        return this.uniProtToResourceIdentifiers;
    }

    public boolean zincURLHasContent(String zincId) {
        String accessURL = getAccessURLTemplate().replace("###ID###", zincId).replaceFirst("/$", ".csv");
        try {
            return urlHasContent(new URL(accessURL));
        } catch (IOException e) {
            logger.error("Unable to get URL content from " + accessURL + ": " + e);
            return false;
        }
    }

    /**
     * Checks whether a ZINC15 CSV listing has at least one row after its header.
     *
     * @throws IllegalStateException if ZINC15 answers with a redirect (e.g. to its CAPTCHA page), or with anything
     * but a CSV listing with a zinc_id column: then every identifier would be wrongly kept or dropped, so processing
     * stops rather than guess
     * @throws IOException for any other failure: another status (e.g. 404 or 503), a timeout or a refused
     * connection. As before this check, the caller logs it and counts the ortholog as having no content, so a
     * ZINC15 outage drops links (logged per ortholog) rather than stopping the run
     */
    static boolean urlHasContent(URL url) throws IOException {
        HttpURLConnection httpURLConnection = (HttpURLConnection) url.openConnection();
        httpURLConnection.setInstanceFollowRedirects(false);
        httpURLConnection.setConnectTimeout(ONE_MINUTE_IN_MILLISECONDS);
        httpURLConnection.setReadTimeout(ONE_MINUTE_IN_MILLISECONDS);

        try {
            int responseCode = httpURLConnection.getResponseCode();
            if (responseCode >= 300 && responseCode < 400) {
                throw new IllegalStateException("ZINC15 answered " + url.getHost() + url.getPath() + " with HTTP " +
                    responseCode + ZincBasicFileRetriever.describeRedirect(httpURLConnection) +
                    ZincBasicFileRetriever.explainCaptchaRedirect(httpURLConnection));
            }
            if (responseCode != HttpURLConnection.HTTP_OK) {
                throw new IOException("HTTP " + responseCode);
            }

            String contentType = httpURLConnection.getContentType();
            if (contentType != null && contentType.toLowerCase().contains("html")) {
                throw new IllegalStateException("ZINC15 answered " + url.getHost() + url.getPath() + " with " +
                    contentType + " (an error or CAPTCHA page) instead of a CSV listing");
            }

            List<String> lines = getLines(httpURLConnection);
            if (lines.isEmpty()) {
                // What ZINC15 sends for a listing with no rows is not known (archived listings all have rows), so an
                // empty body counts as no content, as before this check; an error or CAPTCHA page is never empty
                return false;
            }
            if (!hasZincIdColumn(lines.get(0))) {
                throw new IllegalStateException("ZINC15 answered " + url.getHost() + url.getPath() +
                    " with something other than a CSV listing with a " + LISTING_ZINC_ID_COLUMN + " column");
            }

            return lines.size() > 1;
        } finally {
            httpURLConnection.disconnect();
        }
    }

    private Path getFilePath() {
        return this.filePath;
    }

    /**
     * Allows for a byte order mark, spaces, quotes and case in the header, none of which ZINC15 is known to send:
     * refusing a real listing over them would stop the run.
     */
    static boolean hasZincIdColumn(String headerLine) {
        for (String column : headerLine.replace("\uFEFF", "").split(",")) {
            if (column.trim().replace("\"", "").equalsIgnoreCase(LISTING_ZINC_ID_COLUMN)) {
                return true;
            }
        }
        return false;
    }

    private static List<String> getLines(HttpURLConnection httpURLConnection) throws IOException {
        List<String> urlContentLines = new ArrayList<>();
        try (InputStream inputStream = httpURLConnection.getInputStream();
             InputStreamReader inputStreamReader = new InputStreamReader(inputStream, StandardCharsets.UTF_8);
             BufferedReader bufferedReader = new BufferedReader(inputStreamReader)) {

            String line;
            while ((line = bufferedReader.readLine()) != null) {
                urlContentLines.add(line);
            }
        }
        return urlContentLines;
    }

    private String getAccessURLTemplate() {
        if (this.accessURLTemplate != null) {
            return this.accessURLTemplate;
        }
        return ResourceJSONParser.getResourceJSONObject(getZincReferenceName())
            .getJSONObject("referenceDatabase").getString("accessURL");
    }

    private String getZincReferenceName() {
        return this.zincReferenceName;
    }

}
