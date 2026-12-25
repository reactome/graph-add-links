package org.reactome.resource.zincsubstances;

import org.reactome.utils.zinc.ZincFileFormat;
import org.reactome.utils.zinc.ZincSingleFileRetriever;

/**
 * @author Joel Weiser (joel.weiser@oicr.on.ca)
 *         Created 1/30/2024
 */
public class ZincSubstancesFileRetriever extends ZincSingleFileRetriever {
    public ZincSubstancesFileRetriever() {
        super("ZincSubstances", ZincFileFormat.ORTHOLOGS_CSV);
    }
}
