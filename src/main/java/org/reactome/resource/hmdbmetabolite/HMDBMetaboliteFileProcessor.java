package org.reactome.resource.hmdbmetabolite;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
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

/**
 * @author Joel Weiser (joel.weiser@oicr.on.ca)
 *         Created 11/20/2023
 */
public class HMDBMetaboliteFileProcessor implements FileProcessor {
    private static final Logger logger = LogManager.getLogger();

    /** The name of the XML file in HMDB's metabolites archive. */
    static final String ZIP_ENTRY_NAME = "hmdb_metabolites.xml";

    private Path filePath;
    private Map<String, Set<String>> chEBIToResourceIdentifiers;

    public HMDBMetaboliteFileProcessor(Path filePath) throws IOException {
        this.filePath = filePath;
    }

    @Override
    public Map<String, Set<String>> getSourceToResourceIdentifiers() throws IOException {
        if (chEBIToResourceIdentifiers == null || chEBIToResourceIdentifiers.isEmpty()) {
            unzipFile(getFilePath(), ZIP_ENTRY_NAME);
            transformHMDBMetaboliteXML();

            this.chEBIToResourceIdentifiers = new HashMap<>();

            Files.readAllLines(getTransformedFilePath()).forEach(line -> {
                String[] lineColumns = line.split("\t");

                if (lineColumns.length >= 2) {
                    String hmdbMetaboliteId = lineColumns[0];
                    String chEBIId = lineColumns[1];

                    if (!chEBIId.isEmpty() && !hmdbMetaboliteId.isEmpty()) {
                        this.chEBIToResourceIdentifiers.computeIfAbsent(
                            chEBIId, k -> new HashSet<>()).add(hmdbMetaboliteId);
                    }
                }
            });
        }

        return this.chEBIToResourceIdentifiers;
    }

    private void transformHMDBMetaboliteXML() {
        TransformerFactory factory = newSecureTransformerFactory();

        Source source = new StreamSource(this.getClass().getClassLoader().getResourceAsStream(
            "xml_transformers/hmdb_metabolites_transform.xsl"));
        Transformer transformer;
        try {
            transformer = factory.newTransformer(source);

            Source xmlSource = new StreamSource(getUnzippedFilePath().toString());
            Result outputTarget =  new StreamResult(new File(getTransformedFilePath().toString()));
            transformer.transform(xmlSource, outputTarget);
        } catch (TransformerException e) {
            throw new RuntimeException("Unable to transform HMDB metabolites XML" ,e);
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
