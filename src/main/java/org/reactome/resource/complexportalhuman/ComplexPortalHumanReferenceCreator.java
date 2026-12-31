package org.reactome.resource.complexportalhuman;

import org.reactome.resource.complexportal.ComplexPortalReferenceCreator;

import java.util.Map;
import java.util.Set;

/**
 * @author Joel Weiser (joel.weiser@oicr.on.ca)
 *         Created 11/19/2023
 */
public class ComplexPortalHumanReferenceCreator extends ComplexPortalReferenceCreator {

    public ComplexPortalHumanReferenceCreator(Map<String, Set<String>> sourceIdentifierToResourceIdentifiers) {
        super("ComplexPortalHuman", sourceIdentifierToResourceIdentifiers);
    }
}
