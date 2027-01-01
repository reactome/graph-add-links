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
import java.util.Arrays;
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
 * without a CID came last. Other values are skipped too, with a warning, as they suggest a changed format. The
 * resource fails if the PharmacoDB file lacks a column read here, or if no ligand is linked.
 *
 * @author Joel Weiser (joel.weiser@oicr.on.ca)
 *         Created 12/6/2023
 */
public class PharmacoDBFileProcessor implements FileProcessor {
    private static final Logger logger = LogManager.getLogger();

    private static final String CID_COLUMN = "cid";
    private static final String PHARMACODB_ID_COLUMN = "PharmacoDB.uid";
    private static final String STATUS_COLUMN = "PharmacoDB.status";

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

        if (guideToPharmacology2PharmacoDB.isEmpty()) {
            throw new IllegalStateException("PharmacoDB: none of the " + guideToPharmacology2PubChem.size() +
                " Guide to Pharmacology ligands with a PubChem CID matched any of the " + pubChem2PharmacoDB.size() +
                " PubChem CIDs of present PharmacoDB compounds; check the formats of " + getGuideToPharmacologyFilePath() +
                " and " + getPharmacoDBMappingFilePath());
        }
        return guideToPharmacology2PharmacoDB;
    }

    Map<String, String> processGuideToPharmacologyFile() {
        Map<String, String> guideToPharmacology2PubChem = new HashMap<>();
        CIDCounts cidCounts = new CIDCounts();

        try(CSVParser parser = getCSVParser(getGuideToPharmacologyFilePath())) {
            for (CSVRecord record : parser) {
                String ligandId = record.get("Ligand id").trim();
                String pubChemId = record.get("PubChem CID").trim();
                if (cidCounts.isValid(pubChemId)) {
                    guideToPharmacology2PubChem.put(ligandId, pubChemId);
                }
            }
        } catch (IOException e) {
            throw new RuntimeException("Unable to parse Guide To Pharmacology file", e);
        }

        cidCounts.log("Guide to Pharmacology", guideToPharmacology2PubChem.size() + " ligands with a PubChem CID",
            "ligands");
        return guideToPharmacology2PubChem;
    }

    Map<String, Set<String>> processPharmacoDBFile() {
        Map<String, Set<String>> pubChem2PharmacoDB = new HashMap<>();
        CIDCounts cidCounts = new CIDCounts();

        try (CSVParser parser = new CSVParser(
            Files.newBufferedReader(getPharmacoDBMappingFilePath(), StandardCharsets.UTF_8),
            CSVFormat.DEFAULT.withFirstRecordAsHeader())) {

            checkPharmacoDBColumns(parser);
            for (CSVRecord record : parser) {
                String status = record.get(STATUS_COLUMN);
                String pubChemId = record.get(CID_COLUMN).trim();
                String pharmacoDBId = record.get(PHARMACODB_ID_COLUMN).trim();
                if (!status.trim().equalsIgnoreCase("present") || !isValidPharmacoDBId(pharmacoDBId)) {
                    continue;
                }
                if (cidCounts.isValid(pubChemId)) {
                    pubChem2PharmacoDB.computeIfAbsent(pubChemId, k -> new TreeSet<>()).add(pharmacoDBId);
                }
            }
        } catch (IOException e) {
            throw new RuntimeException("Unable to parse PharmacoDB file",e);
        }

        pubChem2PharmacoDB.forEach((pubChemId, pharmacoDBIds) -> {
            if (pharmacoDBIds.size() > 1) {
                logger.warn("PharmacoDB: PubChem CID " + pubChemId + " is shared by " + pharmacoDBIds.size() +
                    " compounds " + pharmacoDBIds + "; a ligand with this CID is linked to all of them");
            }
        });
        cidCounts.log("PharmacoDB", pubChem2PharmacoDB.size() + " PubChem CIDs with a present compound",
            "present compounds");
        return pubChem2PharmacoDB;
    }

    private void checkPharmacoDBColumns(CSVParser parser) {
        Set<String> missingColumns = new TreeSet<>(Arrays.asList(CID_COLUMN, PHARMACODB_ID_COLUMN, STATUS_COLUMN));
        missingColumns.removeAll(parser.getHeaderMap().keySet());
        if (!missingColumns.isEmpty()) {
            throw new IllegalStateException("PharmacoDB file " + getPharmacoDBMappingFilePath() +
                " has no column " + missingColumns + "; its header is " + parser.getHeaderMap().keySet());
        }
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

    /**
     * Sorts the PubChem CIDs of one file: valid (all digits), missing (empty or "NA") or malformed (anything else),
     * and logs the counts, with a warning and an example when some are malformed: a changed CID format would
     * otherwise just look like CIDs that are missing.
     */
    static class CIDCounts {
        private int missing;
        private int malformed;
        private String malformedExample;

        boolean isValid(String pubChemId) {
            if (pubChemId.matches("\\d+")) {
                return true;
            }
            if (pubChemId.isEmpty() || pubChemId.equalsIgnoreCase("NA")) {
                missing++;
            } else {
                malformed++;
                if (malformedExample == null) {
                    malformedExample = pubChemId;
                }
            }
            return false;
        }

        int getMissing() {
            return missing;
        }

        int getMalformed() {
            return malformed;
        }

        void log(String fileName, String validDescription, String rowDescription) {
            logger.info(fileName + ": " + validDescription + "; " + missing + " " + rowDescription +
                " without a PubChem CID (empty or \"NA\") skipped");
            if (malformed > 0) {
                logger.warn(fileName + ": " + malformed + " " + rowDescription + " skipped because their PubChem CID " +
                    "is not a number, for example \"" + malformedExample + "\"");
            }
        }
    }
}
