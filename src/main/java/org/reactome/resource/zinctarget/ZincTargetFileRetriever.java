package org.reactome.resource.zinctarget;

import org.reactome.utils.zinc.ZincFileFormat;
import org.reactome.utils.zinc.ZincSingleFileRetriever;

/**
 * @author Joel Weiser (joel.weiser@oicr.on.ca)
 *         Created 11/20/2023
 */
public class ZincTargetFileRetriever extends ZincSingleFileRetriever {

    public ZincTargetFileRetriever() {
        super("ZincTarget", ZincFileFormat.ORTHOLOG_UNIPROT_LIST);
    }
}
