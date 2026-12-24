package org.reactome.resource.zincworlddrugs;

import org.reactome.utils.zinc.ZincFileFormat;
import org.reactome.utils.zinc.ZincSingleFileRetriever;

/**
 * @author Joel Weiser (joel.weiser@oicr.on.ca)
 *         Created 1/30/2024
 */
public class ZincWorldDrugsFileRetriever extends ZincSingleFileRetriever {

    public ZincWorldDrugsFileRetriever() {
        super("ZincWorldDrugs", ZincFileFormat.ORTHOLOGS_CSV);
    }
}
