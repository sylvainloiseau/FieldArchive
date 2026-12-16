package fr.cnrs.lacito.fieldarchive.services;

import org.eclipse.rdf4j.model.IRI;
import org.eclipse.rdf4j.model.Literal;
import org.eclipse.rdf4j.model.Model;
import org.eclipse.rdf4j.model.Resource;
import org.eclipse.rdf4j.model.vocabulary.OWL;
import org.eclipse.rdf4j.model.vocabulary.RDF;
import org.eclipse.rdf4j.model.vocabulary.RDFS;

import java.util.*;

/**
 * Reading OWL class expressions in a parsed ontology file, shared by {@link OntologySchemaExtractor}
 * and {@link RelationClassExtractor}: unions of classes, RDF collections, the first object of a
 * statement and labels.
 */
final class OwlClassExpressions {

    private OwlClassExpressions() {}

    /**
     * The named classes of a class expression, as a flat list: a plain IRI gives itself, an
     * {@code owl:unionOf} its members (nested unions flattened), anything else nothing.
     */
    static List<IRI> namedClassIrisOf(Model model, Resource classExpression) {
        Optional<Resource> unionListHead = model.filter(classExpression, OWL.UNIONOF, null).objects().stream()
                .filter(value -> value instanceof Resource).map(value -> (Resource) value).findFirst();

        if (unionListHead.isPresent()) {
            List<IRI> namedClassIris = new ArrayList<>();
            for (Resource unionMember : readRdfCollection(model, unionListHead.get())) {
                namedClassIris.addAll(namedClassIrisOf(model, unionMember));
            }
            return namedClassIris;
        }

        if (classExpression instanceof IRI classIri) {
            return Collections.singletonList(classIri);
        }
        return Collections.emptyList();
    }

    /** Reads an rdf:List (rdf:first/rdf:rest/rdf:nil) into an ordered list of its member resources. */
    static List<Resource> readRdfCollection(Model model, Resource listHead) {
        List<Resource> members = new ArrayList<>();
        Resource currentListNode = listHead;
        Set<Resource> visitedListNodes = new HashSet<>(); // guard against malformed cyclic lists
        while (currentListNode != null && !currentListNode.equals(RDF.NIL) && visitedListNodes.add(currentListNode)) {
            firstResourceObject(model, currentListNode, RDF.FIRST).ifPresent(members::add);
            currentListNode = firstResourceObject(model, currentListNode, RDF.REST).orElse(null);
        }
        return members;
    }

    static Optional<IRI> firstIriObject(Model model, Resource subject, IRI predicate) {
        return model.filter(subject, predicate, null).objects().stream()
                .filter(value -> value instanceof IRI).map(value -> (IRI) value).findFirst();
    }

    static Optional<Resource> firstResourceObject(Model model, Resource subject, IRI predicate) {
        return model.filter(subject, predicate, null).objects().stream()
                .filter(value -> value instanceof Resource).map(value -> (Resource) value).findFirst();
    }

    /** The English {@code rdfs:label}, else one without language, else a French one. */
    static Optional<String> englishLabelOf(Model model, IRI subject) {
        List<Literal> labels = model.filter(subject, RDFS.LABEL, null).objects().stream()
                .filter(value -> value instanceof Literal).map(value -> (Literal) value).toList();
        for (String preferredLanguage : List.of("en", "", "fr")) {
            for (Literal label : labels) {
                if (label.getLanguage().orElse("").equals(preferredLanguage)) return Optional.of(label.getLabel());
            }
        }
        return Optional.empty();
    }
}
