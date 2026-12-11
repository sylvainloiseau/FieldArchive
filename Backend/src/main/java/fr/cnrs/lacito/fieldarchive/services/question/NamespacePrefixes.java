package fr.cnrs.lacito.fieldarchive.services.question;

import fr.cnrs.lacito.fieldarchive.core.RdfNamespaces;
import fr.cnrs.lacito.fieldarchive.services.OntologyService;
import org.springframework.stereotype.Component;

import java.util.*;

/**
 * Prefix ↔ namespace map used to write compact prompts and to read the model's answers.
 * Built from the configured ontology names in {@code configuration.json} (configuration,
 * not ontology content) plus a few standard vocabularies. Namespaces met in the data that
 * are neither get generated prefixes ({@code ns1}, {@code ns2}…) by {@link #forData}.
 */
@Component
public class NamespacePrefixes {

    private final Map<String, String> standardAndConfiguredNamespaceByPrefix = new LinkedHashMap<>(); // prefix -> namespace

    public NamespacePrefixes(OntologyService ontologyService) {
        standardAndConfiguredNamespaceByPrefix.put("rico", RdfNamespaces.RICO_NAMESPACE);
        standardAndConfiguredNamespaceByPrefix.put("rdf", "http://www.w3.org/1999/02/22-rdf-syntax-ns#");
        standardAndConfiguredNamespaceByPrefix.put("rdfs", "http://www.w3.org/2000/01/rdf-schema#");
        standardAndConfiguredNamespaceByPrefix.put("xsd", "http://www.w3.org/2001/XMLSchema#");
        standardAndConfiguredNamespaceByPrefix.put("owl", "http://www.w3.org/2002/07/owl#");
        standardAndConfiguredNamespaceByPrefix.put("dcterms", "http://purl.org/dc/terms/");
        ontologyService.getOntologyParametersByNamespaceKey().forEach((namespaceKey, ontologyParameters) -> {
            Object configuredPrefix = ontologyParameters.get("name");
            if (configuredPrefix == null) return;
            String namespaceWithSeparator = (namespaceKey.endsWith("#") || namespaceKey.endsWith("/")) ? namespaceKey : namespaceKey + "#";
            standardAndConfiguredNamespaceByPrefix.putIfAbsent(configuredPrefix.toString(), namespaceWithSeparator);
        });
    }

    /** Standard + configured prefixes, plus generated ones for the given namespaces seen in data. */
    public Map<String, String> withGeneratedPrefixesFor(Collection<String> dataNamespaces) {
        Map<String, String> namespaceByPrefix = new LinkedHashMap<>(standardAndConfiguredNamespaceByPrefix);
        int generatedPrefixNumber = 1;
        for (String dataNamespace : dataNamespaces) {
            if (dataNamespace == null || dataNamespace.isBlank() || namespaceByPrefix.containsValue(dataNamespace)) continue;
            while (namespaceByPrefix.containsKey("ns" + generatedPrefixNumber)) generatedPrefixNumber++;
            namespaceByPrefix.put("ns" + generatedPrefixNumber, dataNamespace);
        }
        return namespaceByPrefix;
    }

    public Map<String, String> standardAndConfigured() {
        return Collections.unmodifiableMap(standardAndConfiguredNamespaceByPrefix);
    }

    public static String namespaceWithSeparatorOf(String iri) {
        int separatorIndex = Math.max(iri.lastIndexOf('#'), iri.lastIndexOf('/'));
        return separatorIndex < 0 ? iri : iri.substring(0, separatorIndex + 1);
    }

    public static String localNameOf(String iri) {
        int separatorIndex = Math.max(iri.lastIndexOf('#'), iri.lastIndexOf('/'));
        return separatorIndex < 0 ? iri : iri.substring(separatorIndex + 1);
    }

    /** Compact form when a prefix is known and the local name is simple, else {@code <iri>}. */
    public static String toCurieOrBracketedIri(String iri, Map<String, String> namespaceByPrefix) {
        if (iri == null) return "";
        for (Map.Entry<String, String> prefixAndNamespace : namespaceByPrefix.entrySet()) {
            if (iri.startsWith(prefixAndNamespace.getValue())) {
                String localName = iri.substring(prefixAndNamespace.getValue().length());
                if (localName.matches("[A-Za-z_][A-Za-z0-9_\\-]*")) return prefixAndNamespace.getKey() + ":" + localName;
            }
        }
        return "<" + iri + ">";
    }

    public String toCurieOrBracketedIri(String iri) {
        return toCurieOrBracketedIri(iri, standardAndConfiguredNamespaceByPrefix);
    }

    /** Full IRI from a CURIE or an IRI (with or without angle brackets); the input unchanged if unknown. */
    public static String expandCurie(String curieOrIri, Map<String, String> namespaceByPrefix) {
        if (curieOrIri == null) return null;
        String trimmed = curieOrIri.trim();
        if (trimmed.startsWith("<") && trimmed.endsWith(">")) return trimmed.substring(1, trimmed.length() - 1);
        if (trimmed.startsWith("http://") || trimmed.startsWith("https://") || trimmed.startsWith("urn:")) return trimmed;
        int colonIndex = trimmed.indexOf(':');
        if (colonIndex > 0) {
            String namespace = namespaceByPrefix.get(trimmed.substring(0, colonIndex));
            if (namespace != null) return namespace + trimmed.substring(colonIndex + 1);
        }
        return trimmed;
    }

    public String expandCurie(String curieOrIri) {
        return expandCurie(curieOrIri, standardAndConfiguredNamespaceByPrefix);
    }

    public static String sparqlPrefixDeclarations(Map<String, String> namespaceByPrefix) {
        StringBuilder declarations = new StringBuilder();
        namespaceByPrefix.forEach((prefix, namespace) -> declarations.append("PREFIX ").append(prefix).append(": <").append(namespace).append(">\n"));
        return declarations.toString();
    }
}
