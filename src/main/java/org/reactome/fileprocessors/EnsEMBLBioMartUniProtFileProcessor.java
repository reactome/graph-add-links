package org.reactome.fileprocessors;

import org.reactome.otheridentifiers.EnsEMBLBioMartUtils;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.Stream;

/**
 * Reads the EnsEMBL BioMart "&lt;species&gt;_uniprot" files (one per species, lines of
 * "gene \t transcript \t peptide \t UniProt accession") into a mapping of UniProt accession to one Ensembl identifier
 * column, kept per species.
 *
 * EnsEMBL BioMart can list another species' UniProt accession for a gene (e.g. fly gene FBgn0035148 lists mouse
 * Q9DBG9). Merging every species into one map made such an accession take the Ensembl identifiers of whichever
 * species file came last, or get a foreign species' identifiers outright (#57). So the mapping is kept per species,
 * and {@link org.reactome.referencecreators.SpeciesScopedUniProtReferenceCreator} gives each ReferenceGeneProduct
 * only the identifiers of its own species.
 */
public abstract class EnsEMBLBioMartUniProtFileProcessor implements FileProcessor {
    private static final int UNIPROT_IDENTIFIER_INDEX = 3;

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
     * Every species' identifiers for each accession, combined. For counting identifier pairs only: links must come
     * from {@link #getSpeciesToUniProtToEnsEMBLIdentifiers()}, so that a ReferenceGeneProduct gets only its own
     * species' identifiers.
     */
    @Override
    public Map<String, Set<String>> getSourceToResourceIdentifiers() throws IOException {
        Map<String, Set<String>> uniProtToEnsEMBLIdentifiers = new HashMap<>();
        for (Map<String, Set<String>> speciesMap : getSpeciesToUniProtToEnsEMBLIdentifiers().values()) {
            for (Map.Entry<String, Set<String>> entry : speciesMap.entrySet()) {
                uniProtToEnsEMBLIdentifiers.computeIfAbsent(entry.getKey(), k -> new HashSet<>())
                    .addAll(entry.getValue());
            }
        }
        return uniProtToEnsEMBLIdentifiers;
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

    private Map<String, Set<String>> getUniProtToEnsEMBLIdentifiers(Path uniProtFilePath) throws IOException {
        Map<String, Set<String>> uniProtToEnsEMBLIdentifiers = new HashMap<>();
        try (Stream<String> lines = Files.lines(uniProtFilePath)) {
            lines.forEach(fileLine -> {
                String[] columns = fileLine.split("\t");
                uniProtToEnsEMBLIdentifiers.computeIfAbsent(columns[UNIPROT_IDENTIFIER_INDEX], k -> new HashSet<>())
                    .add(columns[getEnsEMBLIdentifierIndex()]);
            });
        }
        return uniProtToEnsEMBLIdentifiers;
    }
}
