package org.reactome.resource.explorenz;

import org.reactome.referencecreators.UniProtDatabaseIdentifierReferenceCreator;

import java.util.Map;
import java.util.Set;

/**
 * @author Joel Weiser (joel.weiser@oicr.on.ca)
 *         Created 12/16/2026
 */
public class ExplorEnzReferenceCreator extends UniProtDatabaseIdentifierReferenceCreator {

    public ExplorEnzReferenceCreator(Map<String, Set<String>> uniProtToResourceIdentifiers) {
        super("ExplorEnz", uniProtToResourceIdentifiers);
    }
}
