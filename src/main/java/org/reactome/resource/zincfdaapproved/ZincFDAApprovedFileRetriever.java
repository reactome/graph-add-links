package org.reactome.resource.zincfdaapproved;

import org.reactome.utils.zinc.ZincFileFormat;
import org.reactome.utils.zinc.ZincSingleFileRetriever;

/**
 * @author Joel Weiser (joel.weiser@oicr.on.ca)
 *         Created 1/30/2024
 */
public class ZincFDAApprovedFileRetriever extends ZincSingleFileRetriever {

    public ZincFDAApprovedFileRetriever() {
        super("ZincFDAApproved", ZincFileFormat.ORTHOLOGS_CSV);
    }
}
