package org.reactome.resource.hmdbprotein;

import org.reactome.fileprocessors.FileProcessor;

import javax.xml.transform.*;
import javax.xml.transform.stream.StreamResult;
import javax.xml.transform.stream.StreamSource;
import java.io.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;

import static org.reactome.utils.FileUtils.unzipFile;
import static org.reactome.utils.XMLUtils.newSecureTransformerFactory;
import static org.reactome.utils.UniProtUtils.isValidUniProtId;

/**
 * @author Joel Weiser (joel.weiser@oicr.on.ca)
 *         Created 11/20/2023
 */
public class HMDBProteinFileProcessor implements FileProcessor {
    /** The name of the XML file in HMDB's proteins archive. */
    static final String ZIP_ENTRY_NAME = "hmdb_proteins.xml";

    private Path filePath;
    private Map<String, Set<String>> uniProtToResourceIdentifiers;

    public HMDBProteinFileProcessor(Path filePath) throws IOException {
        this.filePath = filePath;
    }

    @Override
    public Map<String, Set<String>> getSourceToResourceIdentifiers() throws IOException {
        unzipFile(getFilePath(), ZIP_ENTRY_NAME);
        transformHMDBProteinXML();

        if (uniProtToResourceIdentifiers == null || uniProtToResourceIdentifiers.isEmpty()) {
            this.uniProtToResourceIdentifiers = new HashMap<>();

            Files.readAllLines(getTransformedFilePath()).forEach(line -> {
                String[] lineColumns = line.split("\t");

                if (lineColumns.length >= 2) {
                    String hmdbProteinId = lineColumns[0];
                    String uniProtId = lineColumns[1];

                    if (!uniProtId.isEmpty() && isValidUniProtId(uniProtId) && !hmdbProteinId.isEmpty()) {
                        this.uniProtToResourceIdentifiers.computeIfAbsent(
                            uniProtId, k -> new HashSet<>()).add(hmdbProteinId);
                    }
                }
            });
        }

        return this.uniProtToResourceIdentifiers;
    }

    private void transformHMDBProteinXML() {
        TransformerFactory factory = newSecureTransformerFactory();

        Source source = new StreamSource(this.getClass().getClassLoader().getResourceAsStream(
            "xml_transformers/hmdb_protein_transform.xsl"));
        Transformer transformer;
        try {
            transformer = factory.newTransformer(source);

            Source xmlSource = new StreamSource(getUnzippedFilePath().toString());
            Result outputTarget =  new StreamResult(new File(getTransformedFilePath().toString()));
            transformer.transform(xmlSource, outputTarget);
        } catch (TransformerException e) {
            throw new RuntimeException("Unable to transform HMDB protein XML" ,e);
        }
    }

    private Path getTransformedFilePath() {
        return Paths.get(getUnzippedFilePath().toString() + ".transformed.tsv");
    }

    private Path getUnzippedFilePath() {
        return getFilePath().resolveSibling(ZIP_ENTRY_NAME);
    }

    private Path getFilePath() {
        return this.filePath;
    }
}
