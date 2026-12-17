package org.reactome.resource.orphanet;

import org.reactome.retrievers.SingleFileBasicFileRetriever;

/**
 * @author Joel Weiser (joel.weiser@oicr.on.ca)
 *         Created 11/19/2023
 */
public class OrphanetFileRetriever extends SingleFileBasicFileRetriever {

    public OrphanetFileRetriever() {
        super("Orphanet");
    }
}
