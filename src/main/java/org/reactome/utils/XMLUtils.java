package org.reactome.utils;

import javax.xml.XMLConstants;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerConfigurationException;
import javax.xml.transform.TransformerException;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.stream.StreamResult;
import javax.xml.transform.stream.StreamSource;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

import static org.reactome.utils.FileUtils.createTemporaryFileFor;
import static org.reactome.utils.FileUtils.deleteAfterFailure;

/**
 * Helpers for transforming downloaded XML.
 */
public class XMLUtils {

    private XMLUtils() {}

    /**
     * @return a TransformerFactory with secure processing on, which refuses external DTDs, entities and stylesheets,
     * so that a downloaded file declaring an external entity (a local file or a remote DTD) fails to transform
     * instead of bringing that content into the output or fetching from the network
     */
    public static TransformerFactory newSecureTransformerFactory() {
        TransformerFactory factory = TransformerFactory.newInstance();
        try {
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        } catch (TransformerConfigurationException e) {
            throw new IllegalStateException("Unable to turn on secure processing for XML transforms", e);
        }
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_STYLESHEET, "");
        return factory;
    }

    /**
     * Transforms an XML file with a stylesheet from the classpath, using {@link #newSecureTransformerFactory()}. The
     * output is written under a temporary name and moved into place only once the transform has succeeded, so a
     * failed transform leaves any earlier output as it was and no partial file.
     *
     * @param stylesheetResource the stylesheet's path on the classpath
     * @throws TransformerException if the stylesheet or the XML file cannot be processed, including when the XML
     * file declares an external entity or DTD
     * @throws IOException if the stylesheet is missing or a file cannot be written or moved
     */
    public static void transform(String stylesheetResource, Path xmlFile, Path outputFile)
        throws TransformerException, IOException {

        Transformer transformer;
        try (InputStream stylesheet = XMLUtils.class.getClassLoader().getResourceAsStream(stylesheetResource)) {
            if (stylesheet == null) {
                throw new IOException("No stylesheet " + stylesheetResource + " on the classpath");
            }
            transformer = newSecureTransformerFactory().newTransformer(new StreamSource(stylesheet));
        }

        Path temporaryFile = createTemporaryFileFor(outputFile);
        try {
            try (OutputStream output = Files.newOutputStream(temporaryFile)) {
                transformer.transform(new StreamSource(xmlFile.toFile()), new StreamResult(output));
            }
            Files.move(temporaryFile, outputFile, StandardCopyOption.REPLACE_EXISTING);
        } catch (Throwable failure) {
            deleteAfterFailure(temporaryFile, failure);
            throw failure;
        }
    }
}
