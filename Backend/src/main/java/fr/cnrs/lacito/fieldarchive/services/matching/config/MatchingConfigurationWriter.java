package fr.cnrs.lacito.fieldarchive.services.matching.config;

import com.fasterxml.jackson.core.JsonProcessingException;
import fr.cnrs.lacito.fieldarchive.dtos.matching.MatchingConceptDto;
import fr.cnrs.lacito.fieldarchive.dtos.matching.MatchingConfigurationDto;
import fr.cnrs.lacito.fieldarchive.dtos.matching.TypeGroupDto;
import fr.cnrs.lacito.fieldarchive.utils.ProjectJsonFile;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Serialises a configuration for {@code matching-configuration.json}: always the full form
 * (no shorthand, every group with its {@code id}), IRIs compacted to CURIEs with the declared
 * prefixes so that the file stays readable when edited by hand.
 */
public final class MatchingConfigurationWriter {

    private MatchingConfigurationWriter() {}

    public static String toFileJson(MatchingConfigurationDto configurationDto) {
        try {
            return ProjectJsonFile.JSON_MAPPER.writeValueAsString(withCuries(configurationDto));
        } catch (JsonProcessingException unwritable) {
            throw new IllegalStateException(unwritable);
        }
    }

    /** A copy of {@code dto} whose IRIs are CURIEs where a declared prefix applies. */
    public static MatchingConfigurationDto withCuries(MatchingConfigurationDto configurationDto) {
        MatchingConfigurationDto copy = MatchingConfigurationLoader.deepCopy(configurationDto);
        for (TypeGroupDto typeGroup : copy.typeGroups) {
            typeGroup.equivalentTypes = compactAllToCuries(typeGroup.equivalentTypes, copy.prefixes);
            for (MatchingConceptDto concept : typeGroup.concepts.values()) {
                if (concept != null) concept.predicates = compactAllToCuries(concept.predicates, copy.prefixes);
            }
        }
        return copy;
    }

    /** CURIE of {@code iri} with the longest matching namespace of {@code prefixes}, else the IRI. */
    public static String compactToCurie(String iri, Map<String, String> namespaceByPrefix) {
        if (iri == null || namespaceByPrefix == null) return iri;
        String bestPrefix = null;
        String bestNamespace = "";
        for (Map.Entry<String, String> prefixAndNamespace : namespaceByPrefix.entrySet()) {
            String namespace = prefixAndNamespace.getValue();
            if (namespace != null && iri.startsWith(namespace) && namespace.length() > bestNamespace.length()) {
                String localName = iri.substring(namespace.length());
                if (!localName.isEmpty() && !localName.contains("/") && !localName.contains("#")) {
                    bestPrefix = prefixAndNamespace.getKey();
                    bestNamespace = namespace;
                }
            }
        }
        return bestPrefix == null ? iri : bestPrefix + ":" + iri.substring(bestNamespace.length());
    }

    private static List<String> compactAllToCuries(List<String> iris, Map<String, String> namespaceByPrefix) {
        List<String> curies = new ArrayList<>();
        for (String iri : iris) curies.add(compactToCurie(iri, namespaceByPrefix));
        return curies;
    }
}
