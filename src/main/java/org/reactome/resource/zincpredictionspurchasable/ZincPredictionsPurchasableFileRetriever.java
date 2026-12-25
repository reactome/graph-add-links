package org.reactome.resource.zincpredictionspurchasable;

import org.reactome.utils.zinc.ZincFileFormat;
import org.reactome.utils.zinc.ZincSingleFileRetriever;

/**
 * @author Joel Weiser (joel.weiser@oicr.on.ca)
 *         Created 1/30/2024
 */
public class ZincPredictionsPurchasableFileRetriever extends ZincSingleFileRetriever {

    public ZincPredictionsPurchasableFileRetriever() {
        super("ZincPredictionsPurchasable", ZincFileFormat.ORTHOLOGS_CSV);
    }
}
