package org.reactome.resource.zincbiogenic;

import org.reactome.utils.zinc.ZincFileFormat;
import org.reactome.utils.zinc.ZincSingleFileRetriever;

/**
 * @author Joel Weiser (joel.weiser@oicr.on.ca)
 *         Created 12/8/2023
 */
public class ZincBiogenicFileRetriever extends ZincSingleFileRetriever {

    public ZincBiogenicFileRetriever() {
        super("ZincBiogenic", ZincFileFormat.ORTHOLOGS_CSV);
    }
}
