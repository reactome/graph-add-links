package org.reactome.utils;

import javax.xml.XMLConstants;
import javax.xml.transform.TransformerConfigurationException;
import javax.xml.transform.TransformerFactory;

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
}
