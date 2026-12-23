package org.reactome.resource.zincinvestigational;

import org.reactome.utils.zinc.ZincFileFormat;
import org.reactome.utils.zinc.ZincSingleFileRetriever;

/**
 * @author Joel Weiser (joel.weiser@oicr.on.ca)
 *         Created 1/30/2024
 */
public class ZincInvestigationalFileRetriever extends ZincSingleFileRetriever {

    public ZincInvestigationalFileRetriever() {
        super("ZincInvestigational", ZincFileFormat.ORTHOLOGS_CSV);
    }
}
