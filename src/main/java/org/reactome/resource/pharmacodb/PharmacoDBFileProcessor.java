package org.reactome.resource.pharmacodb;

import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.reactome.fileprocessors.FileProcessor;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import static org.reactome.utils.FileUtils.getCSVParser;

/**
 * Links Guide to Pharmacology ligands to PharmacoDB compounds through their PubChem CIDs: a ligand is linked to
 * every PharmacoDB compound present with the same CID.
 *
 * Only CIDs made of digits are joined on. A missing CID is written as an empty cell or as "NA" (PharmacoDB's
 * drugs_with_ids.csv uses "NA"), and joining on those would link every ligand without a CID to whichever compound
 * without a CID came last.
 *
 * @author Joel Weiser (joel.weiser@oicr.on.ca)
 *         Created 12/6/2023
 */
public class PharmacoDBFileProcessor implements FileProcessor {
    private static final Logger logger = LogManager.getLogger();

    private Path guideToPharmacologyMappingFilePath;
    private Path pharmacoDBMappingFilePath;

    public PharmacoDBFileProcessor(Path ...filePaths) {
        if (filePaths.length < 2) {
            throw new IllegalStateException("Two files are required for PharmacoDB - a Guide To Pharmacology " +
                " mapping file and a PharmacoDB mapping file ");
        }

        this.guideToPharmacologyMappingFilePath = filePaths[0];
        this.pharmacoDBMappingFilePath = filePaths[1];
    }

    @Override
    public Map<String, Set<String>> getSourceToResourceIdentifiers() throws IOException {
        Map<String, String> guideToPharmacology2PubChem = processGuideToPharmacologyFile();
        Map<String, Set<String>> pubChem2PharmacoDB = processPharmacoDBFile();

        Map<String, Set<String>> guideToPharmacology2PharmacoDB = new HashMap<>();
        for (Map.Entry<String, String> entry : guideToPharmacology2PubChem.entrySet()) {
            String guideToPharmacologyId = entry.getKey();
            String pubChemId = entry.getValue();

            for (String pharmacoDBId : pubChem2PharmacoDB.getOrDefault(pubChemId, new TreeSet<>())) {
                guideToPharmacology2PharmacoDB.computeIfAbsent(guideToPharmacologyId, k -> new TreeSet<>())
                    .add(pharmacoDBId);
            }
        }

        return guideToPharmacology2PharmacoDB;
    }

    private Map<String, String> processGuideToPharmacologyFile() {
        Map<String, String> guideToPharmacology2PubChem = new HashMap<>();
        int ligandsWithoutCID = 0;

        try(CSVParser parser = getCSVParser(getGuideToPharmacologyFilePath())) {
            for (CSVRecord record : parser) {
                String ligandId = record.get("Ligand id").trim();
                String pubChemId = record.get("PubChem CID").trim();
                if (isValidPubChemId(pubChemId)) {
                    guideToPharmacology2PubChem.put(ligandId, pubChemId);
                } else {
                    ligandsWithoutCID++;
                }
            }
        } catch (IOException e) {
            throw new RuntimeException("Unable to parse Guide To Pharmacology file", e);
        }

        logger.info("Guide to Pharmacology: " + guideToPharmacology2PubChem.size() + " ligands with a PubChem CID; " +
            ligandsWithoutCID + " without one (empty, \"NA\" or not a number) skipped");
        return guideToPharmacology2PubChem;
    }

    private Map<String, Set<String>> processPharmacoDBFile() {
        Map<String, Set<String>> pubChem2PharmacoDB = new HashMap<>();
        int compoundsWithoutCID = 0;

        try (CSVParser parser = new CSVParser(
            Files.newBufferedReader(getPharmacoDBMappingFilePath(), StandardCharsets.UTF_8),
            CSVFormat.DEFAULT.withFirstRecordAsHeader())) {

            for (CSVRecord record : parser) {
                String status = record.get("PharmacoDB.status");
                String pubChemId = record.get("cid").trim();
                String pharmacoDBId = record.get("PharmacoDB.uid").trim();
                if (!status.trim().equalsIgnoreCase("present") || !isValidPharmacoDBId(pharmacoDBId)) {
                    continue;
                }
                if (!isValidPubChemId(pubChemId)) {
                    compoundsWithoutCID++;
                    continue;
                }
                pubChem2PharmacoDB.computeIfAbsent(pubChemId, k -> new TreeSet<>()).add(pharmacoDBId);
            }
        } catch (IOException e) {
            throw new RuntimeException("Unable to parse PharmacoDB file",e);
        }

        pubChem2PharmacoDB.forEach((pubChemId, pharmacoDBIds) -> {
            if (pharmacoDBIds.size() > 1) {
                logger.warn("PharmacoDB: PubChem CID " + pubChemId + " is shared by " + pharmacoDBIds.size() +
                    " compounds " + pharmacoDBIds + "; ligands with this CID are linked to all of them");
            }
        });
        logger.info("PharmacoDB: " + pubChem2PharmacoDB.size() + " PubChem CIDs with a present compound; " +
            compoundsWithoutCID + " present compounds without a CID (empty, \"NA\" or not a number) skipped");
        return pubChem2PharmacoDB;
    }

    private boolean isValidPubChemId(String pubChemId) {
        return pubChemId.matches("\\d+");
    }

    private boolean isValidPharmacoDBId(String pharmacoDBId) {
        return pharmacoDBId.matches("PDBC\\d+");
    }

    private Path getGuideToPharmacologyFilePath() {
        return this.guideToPharmacologyMappingFilePath;
    }

    private Path getPharmacoDBMappingFilePath() {
        return this.pharmacoDBMappingFilePath;
    }
}
