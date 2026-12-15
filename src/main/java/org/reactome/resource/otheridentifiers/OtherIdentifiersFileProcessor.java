package org.reactome.resource.otheridentifiers;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.reactome.fileprocessors.FileProcessor;
import org.reactome.otheridentifiers.EnsEMBLBioMartUtils;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Builds, per species, the mapping of UniProt accession to "other identifiers" (microarray probes, GO terms,
 * NCBI Gene ids) using EnsEMBL BioMart files.
 *
 * The mapping is kept separate per species: a UniProt accession is joined only to EnsEMBL genes listed in the
 * UniProt file for the same species, and those genes only to identifiers in the same species' other identifiers
 * file. EnsEMBL BioMart can list cross-species UniProt accessions for a gene (e.g. Drosophila genes whose
 * "uniprotswissprot" cross-reference is a mouse accession), so merging all species into one map would attach
 * one species' identifiers to another species' ReferenceGeneProducts.
 *
 * @author Joel Weiser (joel.weiser@oicr.on.ca)
 * Created 7/11/2024
 */
public class OtherIdentifiersFileProcessor implements FileProcessor {

    private static Logger logger = LogManager.getLogger();

    private List<Path> uniProtFilePaths;
    private List<Path> otherIdentifiersFilePaths;
    private Map<String, Map<String, Set<String>>> speciesToUniProtToOtherIdentifiers;

    public OtherIdentifiersFileProcessor(List<Path> uniProtFilePaths, List<Path> otherIdentifiersFilePaths) {
        this.uniProtFilePaths = uniProtFilePaths;
        this.otherIdentifiersFilePaths = otherIdentifiersFilePaths;
    }

    /**
     * Not supported: a mapping keyed only by UniProt accession can't keep species apart.
     * Use {@link #getSpeciesToUniProtToOtherIdentifiers()} instead.
     */
    @Override
    public Map<String, Set<String>> getSourceToResourceIdentifiers() {
        throw new UnsupportedOperationException(
            "Other identifiers must be scoped by species; use getSpeciesToUniProtToOtherIdentifiers()"
        );
    }

    /**
     * @return Map of Reactome species name (Species.displayName) to a map of UniProt accession to the other
     * identifiers of the EnsEMBL genes of that species which the accession maps to
     * @throws IOException Thrown if unable to read a BioMart file
     */
    public Map<String, Map<String, Set<String>>> getSpeciesToUniProtToOtherIdentifiers() throws IOException {
        if (this.speciesToUniProtToOtherIdentifiers == null) {
            this.speciesToUniProtToOtherIdentifiers = createSpeciesToUniProtToOtherIdentifiers();
        }
        return this.speciesToUniProtToOtherIdentifiers;
    }

    private Map<String, Map<String, Set<String>>> createSpeciesToUniProtToOtherIdentifiers() throws IOException {
        logger.info("Getting UniProt to Other Identifiers mapping per species");

        Map<String, Path> speciesToUniProtFilePath = getSpeciesToFilePath(getUniProtFilePaths());
        Map<String, Path> speciesToOtherIdentifiersFilePath = getSpeciesToFilePath(getOtherIdentifiersFilePaths());
        warnOfUnpairedSpecies(speciesToUniProtFilePath, speciesToOtherIdentifiersFilePath);

        Map<String, Map<String, Set<String>>> speciesToUniProtToOtherIdentifiers = new LinkedHashMap<>();
        for (String bioMartSpeciesName : speciesToUniProtFilePath.keySet()) {
            Path otherIdentifiersFilePath = speciesToOtherIdentifiersFilePath.get(bioMartSpeciesName);
            if (otherIdentifiersFilePath == null) {
                continue;
            }

            Map<String, Set<String>> uniProtToOtherIdentifiers = getUniProtIdentifiersToOtherIdentifiers(
                speciesToUniProtFilePath.get(bioMartSpeciesName), otherIdentifiersFilePath
            );
            logger.info(bioMartSpeciesName + ": " + uniProtToOtherIdentifiers.size() +
                " UniProt accessions with other identifiers");

            speciesToUniProtToOtherIdentifiers.put(
                EnsEMBLBioMartUtils.getReactomeSpeciesName(bioMartSpeciesName), uniProtToOtherIdentifiers
            );
        }

        logger.info("Finished getting UniProt to Other Identifiers mapping per species");
        return speciesToUniProtToOtherIdentifiers;
    }

    private Map<String, Set<String>> getUniProtIdentifiersToOtherIdentifiers(
        Path uniProtFilePath, Path otherIdentifiersFilePath) throws IOException {

        Map<String, Set<String>> uniProtIdentifiersToEnsEMBLGeneIdentifiers =
            getUniProtIdentifiersToEnsEMBLGeneIdentifiers(uniProtFilePath);

        Set<String> ensEMBLGeneIdentifiers = getEnsEMBLGeneIdentifiers(uniProtIdentifiersToEnsEMBLGeneIdentifiers);
        Map<String, Set<String>> ensEMBLGeneIdentifiersToOtherIdentifiers =
            getEnsEMBLGeneIdentifiersToOtherIdentifiers(otherIdentifiersFilePath, ensEMBLGeneIdentifiers);

        Map<String, Set<String>> uniProtIdentifiersToOtherIdentifiers = new HashMap<>();
        for (Map.Entry<String, Set<String>> entry : uniProtIdentifiersToEnsEMBLGeneIdentifiers.entrySet()) {
            for (String ensEMBLGeneIdentifier : entry.getValue()) {
                Set<String> otherIdentifiers = ensEMBLGeneIdentifiersToOtherIdentifiers.get(ensEMBLGeneIdentifier);
                if (otherIdentifiers != null) {
                    uniProtIdentifiersToOtherIdentifiers
                        .computeIfAbsent(entry.getKey(), k -> new HashSet<>()).addAll(otherIdentifiers);
                }
            }
        }
        return uniProtIdentifiersToOtherIdentifiers;
    }

    private Map<String, Set<String>> getEnsEMBLGeneIdentifiersToOtherIdentifiers(
        Path otherIdentifiersFilePath, Set<String> ensEMBLGeneIdentifiers) throws IOException {

        Map<String, Set<String>> ensEMBLGeneIdentifiersToOtherIdentifiers = new HashMap<>();

        try (Stream<String> lines = Files.lines(otherIdentifiersFilePath)) {
            lines.forEach(otherIdentifierFileLine -> {
                String ensEMBLGeneIdentifier = parseEnsEMBLGeneIdentifierFromFileLine(otherIdentifierFileLine);
                String otherIdentifier = parseOtherIdentifierFromFileLine(otherIdentifierFileLine);

                if (ensEMBLGeneIdentifiers.contains(ensEMBLGeneIdentifier)) {
                    ensEMBLGeneIdentifiersToOtherIdentifiers.
                        computeIfAbsent(ensEMBLGeneIdentifier, k -> new HashSet<>()).add(otherIdentifier);
                }
            });
        }

        return ensEMBLGeneIdentifiersToOtherIdentifiers;
    }

    private Map<String, Set<String>> getUniProtIdentifiersToEnsEMBLGeneIdentifiers(Path uniProtFilePath)
        throws IOException {

        Map<String, Set<String>> uniProtIdentifiersToEnsEMBLGeneIdentifiers = new HashMap<>();

        try (Stream<String> lines = Files.lines(uniProtFilePath)) {
            lines.forEach(uniProtFileLine -> {
                String uniProtIdentifier = parseUniProtIdentifierFromFileLine(uniProtFileLine);
                String ensEMBLGeneIdentifier = parseEnsEMBLGeneIdentifierFromFileLine(uniProtFileLine);

                uniProtIdentifiersToEnsEMBLGeneIdentifiers.
                    computeIfAbsent(uniProtIdentifier, k -> new HashSet<>()).add(ensEMBLGeneIdentifier);
            });
        }

        return uniProtIdentifiersToEnsEMBLGeneIdentifiers;
    }

    private Set<String> getEnsEMBLGeneIdentifiers(Map<String, Set<String>> uniProtIdentifiersToEnsEMBLGeneIdentifiers) {
        return uniProtIdentifiersToEnsEMBLGeneIdentifiers
            .values()
            .stream()
            .flatMap(Collection::stream)
            .collect(Collectors.toSet());
    }

    /**
     * Keys each BioMart file by its species, taken from the file name prefix (e.g. "mmusculus_uniprot" ->
     * "mmusculus"), as set by the "localName" values in identifier-resources.json.
     */
    private Map<String, Path> getSpeciesToFilePath(List<Path> filePaths) {
        Map<String, Path> speciesToFilePath = new LinkedHashMap<>();
        for (Path filePath : filePaths) {
            String bioMartSpeciesName = getBioMartSpeciesName(filePath);
            // Fail fast on unknown species rather than silently skipping them
            EnsEMBLBioMartUtils.getReactomeSpeciesName(bioMartSpeciesName);

            Path previousFilePath = speciesToFilePath.put(bioMartSpeciesName, filePath);
            if (previousFilePath != null) {
                throw new IllegalStateException(
                    "More than one file for species " + bioMartSpeciesName + ": " + previousFilePath + ", " + filePath
                );
            }
        }
        return speciesToFilePath;
    }

    static String getBioMartSpeciesName(Path filePath) {
        String fileName = filePath.getFileName().toString();
        int separatorIndex = fileName.indexOf('_');
        if (separatorIndex <= 0) {
            throw new IllegalArgumentException(
                "Unable to determine species from BioMart file name " + fileName +
                " (expected <biomartSpecies>_<suffix>)"
            );
        }
        return fileName.substring(0, separatorIndex);
    }

    private void warnOfUnpairedSpecies(
        Map<String, Path> speciesToUniProtFilePath, Map<String, Path> speciesToOtherIdentifiersFilePath) {

        for (String species : speciesToUniProtFilePath.keySet()) {
            if (!speciesToOtherIdentifiersFilePath.containsKey(species)) {
                logger.warn("No other identifiers file configured for species " + species +
                    "; its ReferenceGeneProducts will get no other identifiers");
            }
        }
        for (String species : speciesToOtherIdentifiersFilePath.keySet()) {
            if (!speciesToUniProtFilePath.containsKey(species)) {
                logger.warn("No UniProt file configured for species " + species +
                    "; its other identifiers file will be ignored");
            }
        }
    }

    private String parseEnsEMBLGeneIdentifierFromFileLine(String fileLine) {
        final int ensEMBLGeneIndex = 0;
        return fileLine.split("\t")[ensEMBLGeneIndex];
    }

    private String parseUniProtIdentifierFromFileLine(String fileLine) {
        final int uniProtIndex = 3;
        return fileLine.split("\t")[uniProtIndex];
    }

    private String parseOtherIdentifierFromFileLine(String fileLine) {
        final int otherIdentifierIndex = 3;
        return fileLine.split("\t")[otherIdentifierIndex];
    }

    private List<Path> getUniProtFilePaths() {
        return this.uniProtFilePaths;
    }

    private List<Path> getOtherIdentifiersFilePaths() {
        return this.otherIdentifiersFilePaths;
    }
}
