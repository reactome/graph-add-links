package org.reactome.resource.enzymenomenclature;

import org.reactome.fileprocessors.FileProcessor;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/**
 * Parses the ExPASy ENZYME data file (enzyme.dat) into a mapping of UniProt accessions to EC numbers.
 * Shared by the resources whose identifiers are EC numbers (e.g. ENZYME and ExplorEnz).
 *
 * @author Joel Weiser (joel.weiser@oicr.on.ca)
 *         Created 11/20/2023
 */
public class EnzymeDatFileProcessor implements FileProcessor {
    private Path filePath;
    private Map<String, Set<String>> uniProtToResourceIdentifiers;

    public EnzymeDatFileProcessor(Path filePath) throws IOException {
        this.filePath = filePath;
    }

    @Override
    public Map<String, Set<String>> getSourceToResourceIdentifiers() throws IOException {
        if (uniProtToResourceIdentifiers == null || uniProtToResourceIdentifiers.isEmpty()) {
            Map<String, Set<String>> uniProtToECNumbers = new HashMap<>();

            String ecNumber = "";
            for (String line : Files.readAllLines(getFilePath())) {
                // New mapping entry
                if (line.startsWith("//")) {
                    ecNumber = "";
                }

                // EC Number for mapping entry
                if (line.startsWith("ID")) {
                    line = line.replaceAll("^ID\\W*", "");
                    ecNumber = line.trim();
                }

                // UniProt accessions mapping to EC number, e.g.
                // DR   P07327, ADH1A_HUMAN;  P28469, ADH1A_MACMU;  Q5RBP7, ADH1A_PONAB;
                if (line.startsWith("DR")) {
                    line = line.replaceFirst("^DR\\W*", "");
                    for (String uniProtEntry : line.split(";")) {
                        // Every entry after the first starts with spaces, which must not be part of the accession
                        String uniProtAccession = uniProtEntry.split(",")[0].trim();
                        if (uniProtAccession.isEmpty()) {
                            continue;
                        }

                        if (ecNumber.isEmpty()) {
                            throw new RuntimeException("UniProt accessions found for entry without ecNumber");
                        }
                        uniProtToECNumbers.computeIfAbsent(uniProtAccession, k -> new HashSet<>())
                            .add(ecNumber);
                    }
                }
            }

            if (uniProtToECNumbers.isEmpty()) {
                throw new IllegalStateException(
                    "No UniProt accession maps to an EC number in " + getFilePath() +
                    "; the file is empty or no longer in the enzyme.dat format");
            }
            this.uniProtToResourceIdentifiers = uniProtToECNumbers;
        }

        return this.uniProtToResourceIdentifiers;
    }

    private Path getFilePath() {
        return this.filePath;
    }
}
