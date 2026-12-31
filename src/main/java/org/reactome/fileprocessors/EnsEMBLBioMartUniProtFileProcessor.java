package org.reactome.fileprocessors;

import org.reactome.otheridentifiers.EnsEMBLBioMartUtils;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/**
 * Reads the EnsEMBL BioMart "&lt;species&gt;_uniprot" files (one per species, lines of
 * "gene \t transcript \t peptide \t UniProt accession") into a mapping of UniProt accession to one Ensembl identifier
 * column, kept per species.
 *
 * EnsEMBL BioMart can list another species' UniProt accession for a gene (e.g. fly gene FBgn0035148 lists mouse
 * Q9DBG9). Merging every species into one map made such an accession take the Ensembl identifiers of whichever
 * species file came last, or get a foreign species' identifiers outright (#57). So the mapping is kept per species,
 * and {@link org.reactome.referencecreators.SpeciesScopedUniProtReferenceCreator} gives each ReferenceGeneProduct
 * only the identifiers of its own species. No mapping that combines species is offered.
 */
public abstract class EnsEMBLBioMartUniProtFileProcessor implements FileProcessor {
    private static final int UNIPROT_IDENTIFIER_INDEX = 3;
    // The BioMart query asks for exactly gene, transcript, peptide and the UniProt accession (header="0")
    private static final int COLUMN_COUNT = 4;

    private final Path[] uniProtFilePaths;
    private Map<String, Map<String, Set<String>>> speciesToUniProtToEnsEMBLIdentifiers;

    protected EnsEMBLBioMartUniProtFileProcessor(Path... uniProtFilePaths) {
        this.uniProtFilePaths = uniProtFilePaths;
    }

    /** @return the column of the Ensembl identifier this resource links to (0 gene, 1 transcript, 2 peptide) */
    protected abstract int getEnsEMBLIdentifierIndex();

    /**
     * @return Map of Reactome species name (Species.displayName) to a map of UniProt accession to the Ensembl
     * identifiers that species' BioMart file lists for it
     * @throws IOException Thrown if unable to read a BioMart file
     * @throws IllegalArgumentException if a file's name does not start with a known BioMart species
     * @throws IllegalStateException if two files are for the same species
     */
    public Map<String, Map<String, Set<String>>> getSpeciesToUniProtToEnsEMBLIdentifiers() throws IOException {
        if (this.speciesToUniProtToEnsEMBLIdentifiers == null) {
            this.speciesToUniProtToEnsEMBLIdentifiers = createSpeciesToUniProtToEnsEMBLIdentifiers();
        }
        return this.speciesToUniProtToEnsEMBLIdentifiers;
    }

    /**
     * Not supported: a mapping that combines species would give one species' Ensembl identifiers to another
     * species' ReferenceGeneProducts (#57). Use {@link #getSpeciesToUniProtToEnsEMBLIdentifiers()} instead.
     */
    @Override
    public Map<String, Set<String>> getSourceToResourceIdentifiers() {
        throw new UnsupportedOperationException(
            "EnsEMBL identifiers must be scoped by species; use getSpeciesToUniProtToEnsEMBLIdentifiers()"
        );
    }

    private Map<String, Map<String, Set<String>>> createSpeciesToUniProtToEnsEMBLIdentifiers() throws IOException {
        Map<String, Path> bioMartSpeciesToFilePath = new LinkedHashMap<>();
        for (Path uniProtFilePath : this.uniProtFilePaths) {
            String bioMartSpeciesName = EnsEMBLBioMartUtils.getBioMartSpeciesName(uniProtFilePath);
            Path previousFilePath = bioMartSpeciesToFilePath.put(bioMartSpeciesName, uniProtFilePath);
            if (previousFilePath != null) {
                throw new IllegalStateException(
                    "More than one file for species " + bioMartSpeciesName + ": " + previousFilePath + ", " +
                    uniProtFilePath
                );
            }
        }

        Map<String, Map<String, Set<String>>> speciesToUniProtToEnsEMBLIdentifiers = new LinkedHashMap<>();
        for (Map.Entry<String, Path> entry : bioMartSpeciesToFilePath.entrySet()) {
            speciesToUniProtToEnsEMBLIdentifiers.put(
                EnsEMBLBioMartUtils.getReactomeSpeciesName(entry.getKey()),
                getUniProtToEnsEMBLIdentifiers(entry.getValue())
            );
        }
        return speciesToUniProtToEnsEMBLIdentifiers;
    }

    /**
     * @throws IOException if the file can not be read or is empty, or a line does not have exactly 4 columns or has
     * an empty accession or Ensembl identifier: such a file is not what was downloaded and checked, so nothing from
     * it is used
     */
    private Map<String, Set<String>> getUniProtToEnsEMBLIdentifiers(Path uniProtFilePath) throws IOException {
        Map<String, Set<String>> uniProtToEnsEMBLIdentifiers = new HashMap<>();
        try (BufferedReader reader = Files.newBufferedReader(uniProtFilePath)) {
            String fileLine;
            int lineNumber = 0;
            while ((fileLine = reader.readLine()) != null) {
                lineNumber++;
                String[] columns = fileLine.split("\t", -1);
                if (columns.length != COLUMN_COUNT) {
                    throw new IOException(describeBadLine(uniProtFilePath, lineNumber,
                        "has " + columns.length + " columns, expected " + COLUMN_COUNT));
                }
                String uniProtIdentifier = columns[UNIPROT_IDENTIFIER_INDEX].trim();
                String ensEMBLIdentifier = columns[getEnsEMBLIdentifierIndex()].trim();
                if (uniProtIdentifier.isEmpty() || ensEMBLIdentifier.isEmpty()) {
                    throw new IOException(describeBadLine(uniProtFilePath, lineNumber,
                        "has an empty UniProt accession (column " + (UNIPROT_IDENTIFIER_INDEX + 1) + ") or " +
                        "Ensembl identifier (column " + (getEnsEMBLIdentifierIndex() + 1) + ")"));
                }
                uniProtToEnsEMBLIdentifiers.computeIfAbsent(uniProtIdentifier, k -> new HashSet<>())
                    .add(ensEMBLIdentifier);
            }
        }
        // The download refuses an answer with no rows, so an empty file here is not one it saved
        if (uniProtToEnsEMBLIdentifiers.isEmpty()) {
            throw new IOException("EnsEMBL BioMart file " + uniProtFilePath + " has no lines");
        }
        return uniProtToEnsEMBLIdentifiers;
    }

    private static String describeBadLine(Path uniProtFilePath, int lineNumber, String problem) {
        return "EnsEMBL BioMart file " + uniProtFilePath + " line " + lineNumber + " " + problem;
    }
}
