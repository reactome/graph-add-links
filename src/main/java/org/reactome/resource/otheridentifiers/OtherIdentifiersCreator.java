package org.reactome.resource.otheridentifiers;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.neo4j.driver.Record;
import org.neo4j.driver.Result;
import org.neo4j.driver.Value;
import org.neo4j.driver.Values;
import org.reactome.IdentifierCreator;
import org.reactome.graphdb.ReactomeGraphDatabase;
import org.reactome.graphnodes.IdentifierNode;
import org.reactome.graphnodes.ReferenceGeneProduct;

import java.io.File;
import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.util.*;
import java.util.stream.Collectors;

/**
 * @author Joel Weiser (joel.weiser@oicr.on.ca)
 *         Created 6/17/2024
 */
public class OtherIdentifiersCreator implements IdentifierCreator {

    private static final Logger logger = LogManager.getLogger();

    // Reactome species name (Species.displayName) -> UniProt accession -> other identifiers
    private final Map<String, Map<String, Set<String>>> speciesToUniProtToOtherIdentifiers;
    private Map<Long, List<String>> referenceGeneProductDbIdToOtherIdentifiers;

    public OtherIdentifiersCreator(Map<String, Map<String, Set<String>>> speciesToUniProtToOtherIdentifiers) {
        this.speciesToUniProtToOtherIdentifiers = speciesToUniProtToOtherIdentifiers;
    }

//    public void insertIdentifiers() throws IOException, URISyntaxException {
//        writeCSV();
//        readCSV();
//    }

    public void writeCSV() throws IOException, URISyntaxException {
        Path resourceDirectory = getReferenceCreatorCSVDirectory();

        Files.createDirectories(resourceDirectory);

        writeOtherIdentifierCSVHeader(getOtherIdentifierCSVFilePath());

        logger.info("Creating source database object to external identifiers map...");

        Map<Long, Set<String>> referenceGeneProductDbIdToOtherIdentifiers =
            getReferenceGeneProductDbIdToOtherIdentifiers();

        logger.info("Source to database identifiers map created for " +
            referenceGeneProductDbIdToOtherIdentifiers.size() + " ReferenceGeneProducts");

        logger.info("Writing CSV");
        for (Map.Entry<Long, Set<String>> entry : referenceGeneProductDbIdToOtherIdentifiers.entrySet()) {
            long referenceGeneProductDbId = entry.getKey();
            Set<String> otherIdentifiers = entry.getValue();
            logger.debug("ReferenceGeneProduct dbId: " + referenceGeneProductDbId);
            logger.debug("Other Identifiers: " + otherIdentifiers);

            String otherIdentifiersNotInDatabase =
                otherIdentifiers.stream()
                //.filter(otherIdentifier -> !existsInDatabase(sourceIdentifierNode, otherIdentifier))
                .sorted()
                .collect(Collectors.joining(";"));

            writeCSVForIdentifier(referenceGeneProductDbId, otherIdentifiersNotInDatabase);

        }
        logger.info("CSV data complete");
    }

    public void readCSV() throws URISyntaxException {
        final String csvDirectory = getReferenceCreatorCSVDirectory().toString().replace("\\","/");

        logger.info("Inserting other identifiers...");
        String otherIdentifiersInsertionQuery =
            "USING PERIODIC COMMIT 100\n" +
            "LOAD CSV WITH HEADERS FROM 'file:///" + csvDirectory + "/OtherIdentifiers.csv' AS row\n" +
            "MATCH (rgp:ReferenceGeneProduct {dbId: toInteger(row.SourceDbId)})\n" +
            "SET rgp.otherIdentifier = split(row.OtherIdentifiers, ';')";
        ReactomeGraphDatabase.getSession().run(otherIdentifiersInsertionQuery);
    }

    Path getReferenceCreatorCSVDirectory() throws URISyntaxException {
        return Paths.get(new File("src/main/resources/reference_creator_csv").getAbsolutePath());
    }

    /**
     * Keyed by dbId, not by ReferenceGeneProduct: ReferenceGeneProduct.equals/hashCode compare only the UniProt
     * accession, so a canonical ReferenceGeneProduct and its ReferenceIsoforms (which share the accession) would
     * collapse into one map key and only one of them would get other identifiers.
     */
    private Map<Long, Set<String>> getReferenceGeneProductDbIdToOtherIdentifiers() {
        Map<Long, Set<String>> referenceGeneProductDbIdToOtherIdentifiers = new HashMap<>();

        for (ReferenceGeneProduct referenceGeneProduct : getReferenceGeneProducts()) {
            // Only use identifiers from the ReferenceGeneProduct's own species: EnsEMBL BioMart can map the same
            // UniProt accession to genes of different species
            Map<String, Set<String>> uniProtToOtherIdentifiers =
                this.speciesToUniProtToOtherIdentifiers.get(referenceGeneProduct.getSpeciesName());
            if (uniProtToOtherIdentifiers == null) {
                continue;
            }

            Set<String> otherIdentifiers = uniProtToOtherIdentifiers.get(referenceGeneProduct.getIdentifier());
            if (otherIdentifiers != null && !otherIdentifiers.isEmpty()) {
                referenceGeneProductDbIdToOtherIdentifiers.put(referenceGeneProduct.getDbId(), otherIdentifiers);
            }
        }
        return referenceGeneProductDbIdToOtherIdentifiers;
    }

    private List<ReferenceGeneProduct> getReferenceGeneProducts() {
        return ReferenceGeneProduct.fetchReferenceGeneProductsForUniProtIdentifiers(getUniProtIdentifiers())
            .values().stream().flatMap(Collection::stream).collect(Collectors.toList());
    }

    private Set<String> getUniProtIdentifiers() {
        return this.speciesToUniProtToOtherIdentifiers.values().stream()
            .flatMap(uniProtToOtherIdentifiers -> uniProtToOtherIdentifiers.keySet().stream())
            .collect(Collectors.toSet());
    }

    private boolean existsInDatabase(IdentifierNode sourceIdentifierNode, String otherIdentifier) {
        if (this.referenceGeneProductDbIdToOtherIdentifiers == null) {
            this.referenceGeneProductDbIdToOtherIdentifiers = new HashMap<>();

            String otherIdentifiersQuery =
                "MATCH (rgp:ReferenceGeneProduct)" +
                    " RETURN rgp.dbId AS dbId, rgp.otherIdentifier AS otherIdentifier";

            Result otherIdentifiersQueryResult = ReactomeGraphDatabase.getSession().run(otherIdentifiersQuery);
            while (otherIdentifiersQueryResult.hasNext()) {
                Record otherIdentifiersQueryRecord = otherIdentifiersQueryResult.next();
                //System.out.println(otherIdentifiersQueryRecord.get("dbId"));
                long dbId = otherIdentifiersQueryRecord.get("dbId").asLong();
                List<String> otherIdentifiers = getOtherIdentifiersFromRecord(otherIdentifiersQueryRecord);

                this.referenceGeneProductDbIdToOtherIdentifiers.put(dbId, otherIdentifiers);
            }
//            Set<String> otherIdentifiers = otherIdentifiersQueryResult
//                .stream()
//                .map(record -> record.get(0).asString())
//                .collect(Collectors.toSet());
        }

        return this.referenceGeneProductDbIdToOtherIdentifiers
            .computeIfAbsent(sourceIdentifierNode.getDbId(), k -> new ArrayList<>())
            .contains(otherIdentifier);
    }

    private List<String> getOtherIdentifiersFromRecord(Record otherIdentifiersQueryRecord) {
        Value otherIdentifiersValue = otherIdentifiersQueryRecord.get("otherIdentifier");
        if (otherIdentifiersValue.isNull()) {
            return new ArrayList<>();
        }

        return otherIdentifiersValue.asList(Values.ofString());
    }


    private void writeOtherIdentifierCSVHeader(Path otherIdentifierCSVFilePath) throws IOException {
        final String header = String.join(",",
            "SourceDbId", "OtherIdentifiers"
        ).concat(System.lineSeparator());

        Files.write(
            otherIdentifierCSVFilePath,
            header.getBytes(),
            StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING
        );
    }

    private void writeCSVForIdentifier(long referenceGeneProductDbId, String otherIdentifier)
        throws IOException, URISyntaxException {

        final String line = String.join(",",
            String.valueOf(referenceGeneProductDbId),
            otherIdentifier
        ).concat(System.lineSeparator());

        Files.write(
            getOtherIdentifierCSVFilePath(),
            line.getBytes(),
            StandardOpenOption.APPEND
        );
    }

    private Path getOtherIdentifierCSVFilePath() throws URISyntaxException {
        return getReferenceCreatorCSVDirectory().resolve("OtherIdentifiers.csv");
    }
}
