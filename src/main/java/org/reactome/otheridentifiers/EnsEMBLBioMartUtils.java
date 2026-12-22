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

    /**
     * Queries BioMart and returns only the response lines that have an identifier. Lines are filtered as they are
     * read, so the rows without one (most rows of a microarray response) are never held in memory.
     *
     * @param bioMartSpeciesName EnsEMBL BioMart species name (e.g. "hsapiens")
     * @param searchTerm BioMart attribute to retrieve alongside the gene, transcript and peptide identifiers
     * @return Response lines whose search term column is not empty
     * @throws IOException Thrown if BioMart can not be queried
     */
    public static List<String> queryBioMart(String bioMartSpeciesName, String searchTerm) throws IOException {
        String bioMartQuery = URLEncoder.encode(getBioMartQuery(bioMartSpeciesName, searchTerm), "UTF-8");
        try (BufferedReader reader = openURL(new URL(getBaseBioMartQueryURL() + bioMartQuery))) {
            return getLinesWithIdentifier(reader);
        }
    }

    static List<String> getLinesWithIdentifier(BufferedReader reader) throws IOException {
        List<String> linesWithIdentifier = new ArrayList<>();
        String line;
        while ((line = reader.readLine()) != null) {
            if (hasIdentifier(line)) {
                linesWithIdentifier.add(line);
            }
        }
        return linesWithIdentifier;
    }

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
        List<String> urlContent = new ArrayList<>();
        try (BufferedReader bufferedReader = openURL(url)) {
            String line;
            while ((line = bufferedReader.readLine()) != null) {
                urlContent.add(line);
            }
        }
        return urlContent;
    }

    private static BufferedReader openURL(URL url) throws IOException {
        HttpURLConnection httpURLConnection = (HttpURLConnection) url.openConnection();
        if (httpURLConnection.getResponseCode() != HttpURLConnection.HTTP_OK) {
            throw new RuntimeException("Unable to connect to url " + url);
        }
        return new BufferedReader(new InputStreamReader(httpURLConnection.getInputStream()));
    }

    public static String getBaseBioMartURL() {
        return "https://www.ensembl.org/biomart/martservice?";
    }

    private static boolean hasIdentifier(String line) {
        final int identifierColumnIndex = 3;
        List<String> lineColumns = Arrays.asList(line.split("\t"));
        return lineColumns.size() > identifierColumnIndex && !lineColumns.get(identifierColumnIndex).isEmpty();
    }

    private static String getBaseBioMartQueryURL() {
        return getBaseBioMartURL() + "query=";
    }

    private static String getBioMartQuery(String bioMartSpeciesName, String searchTerm) {
        return String.join(System.lineSeparator(),
            "<?xml version=\"1.0\" encoding=\"UTF-8\"?>",
            "<!DOCTYPE Query>",
            "<Query virtualSchemaName=\"default\" formatter=\"TSV\" header=\"0\" uniqueRows=\"0\" count=\"\" datasetConfigVersion=\"0.6\">",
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
