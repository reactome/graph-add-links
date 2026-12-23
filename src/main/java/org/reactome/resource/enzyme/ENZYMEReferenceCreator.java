package org.reactome.resource.enzyme;

import org.reactome.referencecreators.UniProtDatabaseIdentifierReferenceCreator;

import java.util.Map;
import java.util.Set;

/**
 * @author Joel Weiser (joel.weiser@oicr.on.ca)
 *         Created 12/16/2026
 */
public class ENZYMEReferenceCreator extends UniProtDatabaseIdentifierReferenceCreator {

    public ENZYMEReferenceCreator(Map<String, Set<String>> uniProtToResourceIdentifiers) {
        super("ENZYME", uniProtToResourceIdentifiers);
    }
}
