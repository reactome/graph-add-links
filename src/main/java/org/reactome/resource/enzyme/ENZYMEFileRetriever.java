package org.reactome.resource.enzyme;

import org.reactome.retrievers.SingleFileBasicFileRetriever;

/**
 * @author Joel Weiser (joel.weiser@oicr.on.ca)
 *         Created 12/16/2026
 */
public class ENZYMEFileRetriever extends SingleFileBasicFileRetriever {

    public ENZYMEFileRetriever() {
        super("ENZYME");
    }
}
