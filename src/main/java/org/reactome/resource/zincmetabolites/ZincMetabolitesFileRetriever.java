package org.reactome.resource.zincmetabolites;

import org.reactome.utils.zinc.ZincFileFormat;
import org.reactome.utils.zinc.ZincSingleFileRetriever;

/**
 * @author Joel Weiser (joel.weiser@oicr.on.ca)
 *         Created 1/30/2024
 */
public class ZincMetabolitesFileRetriever extends ZincSingleFileRetriever {

    public ZincMetabolitesFileRetriever() {
        super("ZincMetabolites", ZincFileFormat.ORTHOLOGS_CSV);
    }
}
