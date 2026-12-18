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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * @author Joel Weiser (joel.weiser@oicr.on.ca)
 * Created 7/8/2024
 */
public class EnsEMBLBioMartUtils {

    public static List<String> queryBioMart(String bioMartSpeciesName, String searchTerm) throws IOException {
        String bioMartQuery = URLEncoder.encode(getBioMartQuery(bioMartSpeciesName, searchTerm), "UTF-8");
        return getContentFromURL(new URL(getBaseBioMartQueryURL() + bioMartQuery));
    }

    /**
     * Replaces the file with the lines of fileContent that have an identifier. The lines are written to a temporary
     * file in the same directory and moved into place, so the file never holds a partial download and a fresh
     * download never adds to an old one.
     *
     * @param filePath File to replace
     * @param fileContent All lines of the file, e.g. the BioMart responses for every search term
     * @throws IOException Thrown if the file can not be written
     */
    public static void saveFile(Path filePath, List<String> fileContent) throws IOException {
        List<String> linesWithIdentifier = new ArrayList<>();
        for (String fileContentLine : fileContent) {
            if (hasIdentifier(fileContentLine)) {
                linesWithIdentifier.add(fileContentLine);
            }
        }

        Path directory = filePath.toAbsolutePath().getParent();
        Files.createDirectories(directory);
        Path temporaryFilePath = Files.createTempFile(directory, filePath.getFileName().toString(), ".tmp");
        try {
            Files.write(temporaryFilePath, linesWithIdentifier);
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
        HttpURLConnection httpURLConnection = (HttpURLConnection) url.openConnection();
        if (httpURLConnection.getResponseCode() != HttpURLConnection.HTTP_OK) {
            throw new RuntimeException("Unable to connect to url " + url);
        }

        List<String> urlContent = new ArrayList<>();
        BufferedReader bufferedReader = new BufferedReader(new InputStreamReader(httpURLConnection.getInputStream()));
        String line;
        while ((line = bufferedReader.readLine()) != null) {
            urlContent.add(line);
        }

        return urlContent;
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
