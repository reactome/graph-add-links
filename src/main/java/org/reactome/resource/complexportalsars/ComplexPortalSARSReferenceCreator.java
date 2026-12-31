package org.reactome.resource.complexportalsars;

import org.reactome.resource.complexportal.ComplexPortalReferenceCreator;

import java.util.Map;
import java.util.Set;

/**
 * @author Joel Weiser (joel.weiser@oicr.on.ca)
 *         Created 11/19/2023
 */
public class ComplexPortalSARSReferenceCreator extends ComplexPortalReferenceCreator {

    public ComplexPortalSARSReferenceCreator(Map<String, Set<String>> sourceIdentifierToResourceIdentifiers) {
        super("ComplexPortalSARS", sourceIdentifierToResourceIdentifiers);
    }
}
