package org.reactome.otheridentifiers;

import org.reactome.utils.ConfigParser;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * @author Joel Weiser (joel.weiser@oicr.on.ca)
 * Created 7/8/2024
 */
public class EnsEMBLBioMartUtils {

    public static List<String> queryBioMart(String bioMartSpeciesName, String searchTerm) throws IOException {
        return queryBioMart(
            getBaseBioMartURL(), bioMartSpeciesName, searchTerm, CONNECT_TIMEOUT_MILLISECONDS, READ_TIMEOUT_MILLISECONDS
        );
    }

    /**
     * Queries the BioMart service at baseBioMartURL and returns the result rows that have an identifier, refusing a
     * Query ERROR or an incomplete response (see getCompletedQueryResults). Tests call it with a local server's URL.
     *
     * @param baseBioMartURL BioMart martservice URL, ending in "?"
     * @param bioMartSpeciesName EnsEMBL BioMart species name (dataset name without the "_gene_ensembl" suffix)
     * @param searchTerm BioMart attribute to retrieve with the gene, transcript and peptide identifiers
     * @param connectTimeoutMilliseconds Time allowed to open each connection
     * @param readTimeoutMilliseconds Time allowed to wait for data
     * @return Result rows whose search term column is not empty, without the completion stamp
     * @throws IOException if the query fails, reports an error or is not complete
     */
    static List<String> queryBioMart(String baseBioMartURL, String bioMartSpeciesName, String searchTerm,
                                     int connectTimeoutMilliseconds, int readTimeoutMilliseconds)
        throws IOException {

        String bioMartQuery = URLEncoder.encode(getBioMartQuery(bioMartSpeciesName, searchTerm), "UTF-8");
        String queryDescription = bioMartSpeciesName + "_gene_ensembl/" + searchTerm;
        return readFromURL(
            new URL(baseBioMartURL + "query=" + bioMartQuery), connectTimeoutMilliseconds, readTimeoutMilliseconds,
            reader -> getCompletedQueryResults(reader, queryDescription)
        );
    }

    /**
     * Reads a BioMart query response, checks it and returns its result rows that have an identifier.
     *
     * BioMart reports query errors as text in an HTTP 200 response (e.g. "Query ERROR: ... Dataset ... NOT FOUND"),
     * and a query sent with completionStamp="1" ends a complete answer with a "[success]" line. A response with
     * a Query ERROR line, or without that final stamp (an error or a truncated download), is refused.
     *
     * The response is checked and filtered line by line as it is read, so the rows without an identifier (most rows
     * of a microarray response) are never held in memory. The checks see every line, before the filter.
     *
     * @param response Reader of the BioMart query response
     * @param queryDescription Description of the query (dataset and attribute) for error messages
     * @return The response rows with an identifier; the "[success]" stamp has none
     * @throws IOException if the response reports an error, is not complete or can not be read
     */
    static List<String> getCompletedQueryResults(BufferedReader response, String queryDescription)
        throws IOException {

        List<String> rowsWithIdentifier = new ArrayList<>();
        String lastNonBlankLine = null;
        int lineCount = 0;
        String line;
        while ((line = response.readLine()) != null) {
            lineCount++;
            if (line.trim().startsWith(BIOMART_QUERY_ERROR_PREFIX)) {
                throw new IOException("EnsEMBL BioMart query " + queryDescription + " failed: " + line.trim());
            }
            if (!line.trim().isEmpty()) {
                lastNonBlankLine = line;
            }
            if (hasIdentifier(line)) {
                rowsWithIdentifier.add(line);
            }
        }

        if (lastNonBlankLine == null || !lastNonBlankLine.trim().equals(BIOMART_COMPLETION_STAMP)) {
            throw new IOException(
                "EnsEMBL BioMart query " + queryDescription + " is incomplete: the response (" + lineCount +
                " lines) does not end with " + BIOMART_COMPLETION_STAMP
            );
        }
        return rowsWithIdentifier;
    }

    private static final String BIOMART_QUERY_ERROR_PREFIX = "Query ERROR";
    private static final String BIOMART_COMPLETION_STAMP = "[success]";

    /**
     * Replaces the file with the given lines. The lines are written to a temporary file in the same directory and
     * moved into place, so the file never holds a partial download and a fresh download never adds to an old one.
     *
     * @param filePath File to replace
     * @param fileContent All lines of the file, e.g. the BioMart responses for every search term
     * @throws IOException Thrown if fileContent is empty (BioMart returned no rows with an identifier), leaving any
     * existing file untouched, or if the file can not be written
     */
    public static void saveFile(Path filePath, List<String> fileContent) throws IOException {
        if (fileContent.isEmpty()) {
            throw new IOException(
                "EnsEMBL BioMart returned no rows with an identifier for " + filePath + "; the file was not replaced"
            );
        }

        Path absoluteFilePath = filePath.toAbsolutePath();
        Files.createDirectories(absoluteFilePath.getParent());
        // Files.createTempFile is deliberately not used: it creates the file owner-only (0600), which the move
        // would carry over to the saved file. Creating it without explicit attributes applies the process umask,
        // giving the same permissions a directly written file would have.
        Path temporaryFilePath = absoluteFilePath.resolveSibling(
            absoluteFilePath.getFileName() + "." + UUID.randomUUID() + ".part"
        );
        try {
            Files.write(temporaryFilePath, fileContent, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
            moveIntoPlace(temporaryFilePath, filePath);
        } finally {
            Files.deleteIfExists(temporaryFilePath);
        }
    }

    private static void moveIntoPlace(Path source, Path target) throws IOException {
        try {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    public static List<String> getBioMartSpeciesNames() {
        return new ArrayList<>(BIOMART_SPECIES_NAME_TO_REACTOME_SPECIES_NAME.keySet());
    }

    /**
     * Returns the Reactome species name (Species.displayName) for an EnsEMBL BioMart dataset species prefix
     * (e.g. "mmusculus" -> "Mus musculus").
     *
     * @param bioMartSpeciesName EnsEMBL BioMart species name (dataset name without the "_gene_ensembl" suffix)
     * @return Reactome species display name
     * @throws IllegalArgumentException if the BioMart species name has no known Reactome species
     */
    public static String getReactomeSpeciesName(String bioMartSpeciesName) {
        String reactomeSpeciesName = BIOMART_SPECIES_NAME_TO_REACTOME_SPECIES_NAME.get(bioMartSpeciesName);
        if (reactomeSpeciesName == null) {
            throw new IllegalArgumentException(
                "No Reactome species name known for EnsEMBL BioMart species '" + bioMartSpeciesName + "'. " +
                "Add it to EnsEMBLBioMartUtils.BIOMART_SPECIES_NAME_TO_REACTOME_SPECIES_NAME"
            );
        }
        return reactomeSpeciesName;
    }

    private static final Map<String, String> BIOMART_SPECIES_NAME_TO_REACTOME_SPECIES_NAME;
    static {
        Map<String, String> speciesNames = new LinkedHashMap<>();
        speciesNames.put("btaurus", "Bos taurus");
        speciesNames.put("celegans", "Caenorhabditis elegans");
        speciesNames.put("clfamiliaris", "Canis familiaris");
        speciesNames.put("dmelanogaster", "Drosophila melanogaster");
        speciesNames.put("drerio", "Danio rerio");
        speciesNames.put("ggallus", "Gallus gallus");
        speciesNames.put("hsapiens", "Homo sapiens");
        speciesNames.put("mmusculus", "Mus musculus");
        speciesNames.put("rnorvegicus", "Rattus norvegicus");
        speciesNames.put("scerevisiae", "Saccharomyces cerevisiae");
        speciesNames.put("sscrofa", "Sus scrofa");
        speciesNames.put("xtropicalis", "Xenopus tropicalis");
        BIOMART_SPECIES_NAME_TO_REACTOME_SPECIES_NAME = Collections.unmodifiableMap(speciesNames);
    }

    public static Path getOutputDirectory() {
        return ConfigParser.getDownloadDirectoryPath().resolve("biomart");
    }

    public static List<String> getContentFromURL(URL url) throws IOException {
        return getContentFromURL(url, CONNECT_TIMEOUT_MILLISECONDS, READ_TIMEOUT_MILLISECONDS);
    }

    /**
     * Returns the lines of the url's content, following redirects.
     *
     * @param url URL to read
     * @param connectTimeoutMilliseconds Time allowed to open each connection
     * @param readTimeoutMilliseconds Time allowed to wait for data (the response, or the next part of it)
     * @return Lines of the content
     * @throws java.net.SocketTimeoutException if a connection or read takes longer than allowed
     * @throws IOException if the content cannot be read
     */
    static List<String> getContentFromURL(URL url, int connectTimeoutMilliseconds, int readTimeoutMilliseconds)
        throws IOException {

        return readFromURL(url, connectTimeoutMilliseconds, readTimeoutMilliseconds, bufferedReader -> {
            List<String> urlContent = new ArrayList<>();
            String line;
            while ((line = bufferedReader.readLine()) != null) {
                urlContent.add(line);
            }
            return urlContent;
        });
    }

    private interface ContentReader<T> {
        T read(BufferedReader bufferedReader) throws IOException;
    }

    /**
     * Opens the url, following redirects, and returns what contentReader reads from its content.
     *
     * @throws java.net.SocketTimeoutException if a connection or read takes longer than allowed
     * @throws IOException if the content cannot be read
     */
    private static <T> T readFromURL(URL url, int connectTimeoutMilliseconds, int readTimeoutMilliseconds,
                                     ContentReader<T> contentReader) throws IOException {

        HttpURLConnection httpURLConnection =
            openFollowingRedirects(url, connectTimeoutMilliseconds, readTimeoutMilliseconds);
        try {
            int responseCode = httpURLConnection.getResponseCode();
            if (responseCode != HttpURLConnection.HTTP_OK) {
                throw new RuntimeException(
                    "Unable to connect to url " + httpURLConnection.getURL() + " (HTTP " + responseCode + ")"
                );
            }

            try (BufferedReader bufferedReader =
                     new BufferedReader(new InputStreamReader(httpURLConnection.getInputStream()))) {
                return contentReader.read(bufferedReader);
            }
        } finally {
            httpURLConnection.disconnect();
        }
    }

    /**
     * Opens a connection to the url, following redirects itself: HttpURLConnection does not follow 308
     * (Permanent Redirect), which www.ensembl.org BioMart now answers with to send requests to an archive host.
     * Only redirects to http or https are followed, and never from https to http (see resolveRedirect).
     */
    private static HttpURLConnection openFollowingRedirects(
        URL url, int connectTimeoutMilliseconds, int readTimeoutMilliseconds) throws IOException {

        URL currentURL = url;
        for (int redirectCount = 0; ; redirectCount++) {
            HttpURLConnection httpURLConnection = (HttpURLConnection) currentURL.openConnection();
            int responseCode;
            String location;
            try {
                httpURLConnection.setInstanceFollowRedirects(false);
                httpURLConnection.setConnectTimeout(connectTimeoutMilliseconds);
                httpURLConnection.setReadTimeout(readTimeoutMilliseconds);
                responseCode = httpURLConnection.getResponseCode();
                location = httpURLConnection.getHeaderField("Location");
            } catch (IOException | RuntimeException e) {
                httpURLConnection.disconnect();
                throw e;
            }
            if (!isRedirect(responseCode) || location == null) {
                return httpURLConnection;
            }
            httpURLConnection.disconnect();
            if (redirectCount >= MAX_REDIRECTS) {
                throw new RuntimeException("Too many redirects starting from url " + url);
            }
            currentURL = resolveRedirect(currentURL, location);
        }
    }

    /**
     * Returns the URL a redirect points to, resolving a relative Location against the URL that sent it, and refuses
     * a redirect to anything but http or https, or from https to http: a downgrade would let anyone on the network
     * path serve rows (and a completion stamp) that would be accepted as BioMart's. Resolving and checking in one
     * place means both always use the same URL: the one that answered with the redirect.
     *
     * @param fromURL URL that answered with the redirect
     * @param location The redirect's Location header
     * @return The URL to follow
     * @throws IOException if the Location is malformed or the redirect is not allowed
     */
    static URL resolveRedirect(URL fromURL, String location) throws IOException {
        URL toURL = new URL(fromURL, location);
        String toProtocol = toURL.getProtocol().toLowerCase();
        if (!toProtocol.equals("http") && !toProtocol.equals("https")) {
            throw new IOException("Refusing redirect from " + fromURL + " to non-HTTP url " + toURL);
        }
        if (fromURL.getProtocol().equalsIgnoreCase("https") && toProtocol.equals("http")) {
            throw new IOException("Refusing redirect from " + fromURL + " to insecure url " + toURL);
        }
        return toURL;
    }

    static final int MAX_REDIRECTS = 5;
    private static final int CONNECT_TIMEOUT_MILLISECONDS = 30 * 1000;
    // BioMart can take minutes to start answering a large query, so this allows for a slow first byte
    private static final int READ_TIMEOUT_MILLISECONDS = 5 * 60 * 1000;

    private static boolean isRedirect(int responseCode) {
        return responseCode == HttpURLConnection.HTTP_MOVED_PERM
            || responseCode == HttpURLConnection.HTTP_MOVED_TEMP
            || responseCode == HttpURLConnection.HTTP_SEE_OTHER
            || responseCode == 307
            || responseCode == 308;
    }

    public static String getBaseBioMartURL() {
        return "https://www.ensembl.org/biomart/martservice?";
    }

    private static boolean hasIdentifier(String line) {
        final int identifierColumnIndex = 3;
        List<String> lineColumns = Arrays.asList(line.split("\t"));
        return lineColumns.size() > identifierColumnIndex && !lineColumns.get(identifierColumnIndex).isEmpty();
    }

    private static String getBioMartQuery(String bioMartSpeciesName, String searchTerm) {
        return String.join(System.lineSeparator(),
            "<?xml version=\"1.0\" encoding=\"UTF-8\"?>",
            "<!DOCTYPE Query>",
            "<Query virtualSchemaName=\"default\" formatter=\"TSV\" header=\"0\" uniqueRows=\"0\" count=\"\" datasetConfigVersion=\"0.6\" completionStamp=\"1\">",
            "<Dataset name=\"" + bioMartSpeciesName + "_gene_ensembl\" interface=\"default\">",
            "<Attribute name=\"ensembl_gene_id\" />",
            "<Attribute name=\"ensembl_transcript_id\" />",
            "<Attribute name=\"ensembl_peptide_id\" />",
            "<Attribute name=\"" + searchTerm + "\" />",
            "</Dataset>",
            "</Query>"
        );
    }
}
