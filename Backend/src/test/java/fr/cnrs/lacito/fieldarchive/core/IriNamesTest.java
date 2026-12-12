package fr.cnrs.lacito.fieldarchive.core;

import org.eclipse.rdf4j.model.IRI;
import org.eclipse.rdf4j.model.Model;
import org.eclipse.rdf4j.model.Statement;
import org.eclipse.rdf4j.rio.RDFFormat;
import org.eclipse.rdf4j.rio.Rio;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

import java.io.InputStream;
import java.util.LinkedHashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class IriNamesTest {

    @Test
    void hashIri() {
        assertThat(IriNames.localNameOf("http://x/a#b")).isEqualTo("b");
        assertThat(IriNames.namespaceWithSeparatorOf("http://x/a#b")).isEqualTo("http://x/a#");
        assertThat(IriNames.normalizedNamespaceOf("http://x/a#b")).isEqualTo("http://x/a");
    }

    @Test
    void slashIri() {
        assertThat(IriNames.localNameOf("http://x/a/b")).isEqualTo("b");
        assertThat(IriNames.namespaceWithSeparatorOf("http://x/a/b")).isEqualTo("http://x/a/");
        assertThat(IriNames.normalizedNamespaceOf("http://x/a/b")).isEqualTo("http://x/a");
    }

    @Test
    void iriWithoutSeparator() {
        assertThat(IriNames.localNameOf("urn:x:y")).isEqualTo("urn:x:y");
        assertThat(IriNames.namespaceWithSeparatorOf("urn:x:y")).isEmpty();
        assertThat(IriNames.normalizedNamespaceOf("urn:x:y")).isEqualTo("urn:x:y");
    }

    @Test
    void slashAfterTheHashBelongsToTheLocalName() {
        assertThat(IriNames.localNameOf("http://x/a#b/c")).isEqualTo("b/c");
        assertThat(IriNames.namespaceWithSeparatorOf("http://x/a#b/c")).isEqualTo("http://x/a#");
    }

    @Test
    void trailingSeparator() {
        assertThat(IriNames.withoutTrailingSeparator("http://xmlns.com/foaf/0.1/")).isEqualTo("http://xmlns.com/foaf/0.1");
        assertThat(IriNames.withoutTrailingSeparator("http://www.w3.org/2004/02/skos/core#")).isEqualTo("http://www.w3.org/2004/02/skos/core");
        assertThat(IriNames.withoutTrailingSeparator(RdfNamespaces.RICO_NAMESPACE.substring(0, RdfNamespaces.RICO_NAMESPACE.length() - 1)))
                .isEqualTo("https://www.ica.org/standards/RiC/ontology");
    }

    /** The rules replaced by IriNames: after the first '#' (ontology services), after the last '#' or '/' (prompts). */
    private static String localNameAfterFirstHash(String iri) {
        if (iri.contains("#")) return iri.substring(iri.indexOf('#') + 1);
        int lastSlash = iri.lastIndexOf('/');
        return lastSlash != -1 ? iri.substring(lastSlash + 1) : iri;
    }

    private static String localNameAfterLastHashOrSlash(String iri) {
        return iri.substring(Math.max(iri.lastIndexOf('#'), iri.lastIndexOf('/')) + 1);
    }

    @Test
    void noLocalNameOfTheShippedOntologiesChanges() throws Exception {
        Set<String> iris = new LinkedHashSet<>();
        for (String ontologyFile : new String[]{"rico.rdf", "skos.rdf", "foaf.ttl", "pnv.owl", "bio.rdf", "bibo.rdf", "bibframe.rdf"}) {
            ClassPathResource resource = new ClassPathResource("ontologies/" + ontologyFile);
            RDFFormat format = Rio.getParserFormatForFileName(ontologyFile).orElse(RDFFormat.RDFXML);
            try (InputStream ontologyStream = resource.getInputStream()) {
                Model model;
                try {
                    model = Rio.parse(ontologyStream, "http://example.org/base#", format);
                } catch (org.eclipse.rdf4j.rio.RDFParseException notRdf) {
                    continue; // pnv.owl is OWL/XML, which OntologyService does not read either
                }
                for (Statement statement : model) {
                    if (statement.getSubject() instanceof IRI subject) iris.add(subject.stringValue());
                    iris.add(statement.getPredicate().stringValue());
                    if (statement.getObject() instanceof IRI object) iris.add(object.stringValue());
                }
            }
        }
        assertThat(iris).hasSizeGreaterThan(1000);
        for (String iri : iris) {
            assertThat(IriNames.localNameOf(iri)).as(iri).isEqualTo(localNameAfterFirstHash(iri));
            assertThat(IriNames.localNameOf(iri)).as(iri).isEqualTo(localNameAfterLastHashOrSlash(iri));
        }
    }
}
