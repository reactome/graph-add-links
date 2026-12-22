package org.reactome.resource.vgnc;

import org.reactome.fileprocessors.FileProcessor;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.Stream;

/**
 * @author Joel Weiser (joel.weiser@oicr.on.ca)
 *         Created 11/20/2023
 */
public class VGNCFileProcessor implements FileProcessor {
    // Found by name in the file's header: VGNC, like HGNC, adds and removes columns between
    // releases, and a fixed position silently reads the wrong one.
    static final String VGNC_IDENTIFIER_COLUMN = "vgnc_id";
    static final String UNIPROT_IDENTIFIERS_COLUMN = "uniprot_ids";

    private Path filePath;
    private Map<String, Set<String>> uniProtToResourceIdentifiers;

    public VGNCFileProcessor(Path filePath) throws IOException {
        this.filePath = filePath;
    }

    @Override
    public Map<String, Set<String>> getSourceToResourceIdentifiers() throws IOException {
        if (this.uniProtToResourceIdentifiers == null || this.uniProtToResourceIdentifiers.isEmpty()) {
            Map<String, Set<String>> uniProtToVGNC = new HashMap<>();

            try (Stream<String> lines = Files.lines(getFilePath(), StandardCharsets.ISO_8859_1)) {
                Iterator<String> iterator = lines.iterator();
                if (!iterator.hasNext()) {
                    throw new IllegalStateException("The VGNC file " + getFilePath() + " is empty");
                }
                List<String> header = Arrays.asList(iterator.next().split("\t"));
                int vgncIndex = columnIndex(header, VGNC_IDENTIFIER_COLUMN);
                int uniProtIndex = columnIndex(header, UNIPROT_IDENTIFIERS_COLUMN);

                while (iterator.hasNext()) {
                    String[] lineColumns = iterator.next().split("\t");
                    if (lineColumns.length <= Math.max(vgncIndex, uniProtIndex)) {
                        continue;
                    }
                    String vgncId = lineColumns[vgncIndex].replace("VGNC:", "");
                    String uniProtIdsString = lineColumns[uniProtIndex];

                    if (!vgncId.isEmpty() && !uniProtIdsString.isEmpty()) {
                        for (String uniProtId : uniProtIdsString.split("\\|")) {
                            String accession = uniProtId.replaceAll("\"", "").trim();
                            if (!accession.isEmpty()) {
                                uniProtToVGNC.computeIfAbsent(accession, k -> new HashSet<>()).add(vgncId);
                            }
                        }
                    }
                }
            }

            if (uniProtToVGNC.isEmpty()) {
                throw new IllegalStateException(
                    "No UniProt accession maps to a VGNC identifier in " + getFilePath());
            }
            this.uniProtToResourceIdentifiers = uniProtToVGNC;
        }

        return this.uniProtToResourceIdentifiers;
    }

    private int columnIndex(List<String> header, String column) {
        int index = header.indexOf(column);
        if (index < 0) {
            throw new IllegalStateException(
                "The VGNC file " + getFilePath() + " has no '" + column + "' column; its header is " + header);
        }
        return index;
    }

    private Path getFilePath() {
        return this.filePath;
    }
}
