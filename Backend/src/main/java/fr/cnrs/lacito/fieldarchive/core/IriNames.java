package fr.cnrs.lacito.fieldarchive.core;

/**
 * The parts of an IRI, with one rule everywhere: the separator is the last {@code #}, else the
 * last {@code /}. {@code http://x/a#b} has the namespace {@code http://x/a#} and the local name
 * {@code b}; {@code http://x/a/b} has {@code http://x/a/} and {@code b}; an IRI with neither
 * separator ({@code urn:x:y}) is its own local name, with an empty namespace.
 */
public final class IriNames {

    private IriNames() {}

    private static int separatorIndexOf(String iri) {
        int hashIndex = iri.lastIndexOf('#');
        return hashIndex >= 0 ? hashIndex : iri.lastIndexOf('/');
    }

    /** The part after the separator; the whole IRI when it has none. */
    public static String localNameOf(String iri) {
        return iri.substring(separatorIndexOf(iri) + 1);
    }

    /** The namespace, separator included ({@code http://x/a#}); "" when the IRI has no separator. */
    public static String namespaceWithSeparatorOf(String iri) {
        return iri.substring(0, separatorIndexOf(iri) + 1);
    }

    /** The namespace without its separator ({@code http://x/a}); the whole IRI when it has none. */
    public static String normalizedNamespaceOf(String iri) {
        int separatorIndex = separatorIndexOf(iri);
        return separatorIndex < 0 ? iri : iri.substring(0, separatorIndex);
    }

    /** A namespace (or namespace key) without its trailing {@code #} or {@code /}, if any. */
    public static String withoutTrailingSeparator(String namespace) {
        if (namespace != null && (namespace.endsWith("#") || namespace.endsWith("/"))) {
            return namespace.substring(0, namespace.length() - 1);
        }
        return namespace;
    }
}
