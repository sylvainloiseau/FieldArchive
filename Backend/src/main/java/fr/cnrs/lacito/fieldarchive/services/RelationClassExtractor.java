package fr.cnrs.lacito.fieldarchive.services;

import fr.cnrs.lacito.fieldarchive.core.IriNames;
import fr.cnrs.lacito.fieldarchive.core.RicoRelationTerms;
import fr.cnrs.lacito.fieldarchive.dtos.RelationClassDto;
import fr.cnrs.lacito.fieldarchive.dtos.RelationShape;
import org.eclipse.rdf4j.model.*;
import org.eclipse.rdf4j.model.impl.SimpleValueFactory;
import org.eclipse.rdf4j.model.vocabulary.OWL;
import org.eclipse.rdf4j.model.vocabulary.RDF;
import org.eclipse.rdf4j.model.vocabulary.RDFS;

import java.util.*;

/**
 * The relation classes of RiC-O: every subclass of {@code rico:Relation} with its shape, read from the
 * class definitions of the parsed file.
 * <ul>
 *   <li>source, target and connected types: the {@code owl:onClass} (or {@code owl:allValuesFrom},
 *       {@code owl:someValuesFrom}) of the class's {@code owl:Restriction} on {@code relationHasSource},
 *       {@code relationHasTarget} or {@code relationConnects}, unions flattened; a class without one takes
 *       those of its nearest superclasses that have one;</li>
 *   <li>shape: DIRECTED with a source and a target, else CONNECTING with connected types, else the class
 *       is left out ({@code rico:Relation} itself);</li>
 *   <li>role property: the {@code owl:onProperty} of the class's {@code owl:equivalentClass} restriction
 *       with {@code owl:hasSelf true};</li>
 *   <li>equivalent properties: the properties whose {@code owl:propertyChainAxiom} goes through the role
 *       property: {@code (thingIsSourceOfRelation, role, relationHasTarget)} for the equivalent property,
 *       {@code (thingIsTargetOfRelation, role, relationHasSource)} for its inverse,
 *       {@code (thingIsConnectedToRelation, role, relationConnects)} for a connecting class.</li>
 * </ul>
 * Stateless; {@link OntologyService} runs it once.
 */
public final class RelationClassExtractor {

    private static final ValueFactory VALUE_FACTORY = SimpleValueFactory.getInstance();

    private static final IRI RELATION_CLASS = VALUE_FACTORY.createIRI(RicoRelationTerms.RELATION_CLASS_IRI);
    private static final IRI RELATION_HAS_SOURCE = VALUE_FACTORY.createIRI(RicoRelationTerms.RELATION_HAS_SOURCE_IRI);
    private static final IRI RELATION_HAS_TARGET = VALUE_FACTORY.createIRI(RicoRelationTerms.RELATION_HAS_TARGET_IRI);
    private static final IRI RELATION_CONNECTS = VALUE_FACTORY.createIRI(RicoRelationTerms.RELATION_CONNECTS_IRI);
    private static final IRI THING_IS_SOURCE_OF_RELATION = VALUE_FACTORY.createIRI(RicoRelationTerms.THING_IS_SOURCE_OF_RELATION_IRI);
    private static final IRI THING_IS_TARGET_OF_RELATION = VALUE_FACTORY.createIRI(RicoRelationTerms.THING_IS_TARGET_OF_RELATION_IRI);
    private static final IRI THING_IS_CONNECTED_TO_RELATION = VALUE_FACTORY.createIRI(RicoRelationTerms.THING_IS_CONNECTED_TO_RELATION_IRI);

    private static final IRI OWL_ON_CLASS = VALUE_FACTORY.createIRI("http://www.w3.org/2002/07/owl#onClass");
    private static final IRI OWL_HAS_SELF = VALUE_FACTORY.createIRI("http://www.w3.org/2002/07/owl#hasSelf");
    private static final IRI OWL_PROPERTY_CHAIN_AXIOM = VALUE_FACTORY.createIRI("http://www.w3.org/2002/07/owl#propertyChainAxiom");

    private RelationClassExtractor() {}

    /** The relation classes of a parsed RiC-O file, sorted by local name; empty when it has no {@code rico:Relation}. */
    public static List<RelationClassDto> extractRelationClasses(Model ricoModel) {
        Map<IRI, List<IRI>> directSuperclassesByClass = directNamedSuperclassesByClass(ricoModel);
        Set<IRI> relationSubclasses = subclassesOf(RELATION_CLASS, directSuperclassesByClass);

        Map<IRI, Map<IRI, List<IRI>>> restrictedTypesByPropertyByClass = restrictedTypesByPropertyByClass(ricoModel);
        Map<IRI, IRI> rolePropertyByClass = rolePropertyByClass(ricoModel);
        Map<List<IRI>, IRI> directPropertyByChain = directPropertyByChain(ricoModel);

        List<RelationClassDto> relationClasses = new ArrayList<>();
        for (IRI relationClass : relationSubclasses) {
            List<IRI> sourceTypes = restrictedTypesOf(relationClass, RELATION_HAS_SOURCE, restrictedTypesByPropertyByClass, directSuperclassesByClass);
            List<IRI> targetTypes = restrictedTypesOf(relationClass, RELATION_HAS_TARGET, restrictedTypesByPropertyByClass, directSuperclassesByClass);
            List<IRI> connectedTypes = restrictedTypesOf(relationClass, RELATION_CONNECTS, restrictedTypesByPropertyByClass, directSuperclassesByClass);

            RelationShape shape;
            if (!sourceTypes.isEmpty() && !targetTypes.isEmpty()) shape = RelationShape.DIRECTED;
            else if (!connectedTypes.isEmpty()) shape = RelationShape.CONNECTING;
            else continue; // rico:Relation itself: nothing tells what it links

            IRI roleProperty = rolePropertyByClass.get(relationClass);
            IRI equivalentProperty = null;
            IRI inverseEquivalentProperty = null;
            if (roleProperty != null) {
                if (shape == RelationShape.DIRECTED) {
                    equivalentProperty = directPropertyByChain.get(List.of(THING_IS_SOURCE_OF_RELATION, roleProperty, RELATION_HAS_TARGET));
                    inverseEquivalentProperty = directPropertyByChain.get(List.of(THING_IS_TARGET_OF_RELATION, roleProperty, RELATION_HAS_SOURCE));
                } else {
                    equivalentProperty = directPropertyByChain.get(List.of(THING_IS_CONNECTED_TO_RELATION, roleProperty, RELATION_CONNECTS));
                }
            }

            String relationClassIri = relationClass.stringValue();
            relationClasses.add(new RelationClassDto(
                    relationClassIri,
                    IriNames.localNameOf(relationClassIri),
                    OwlClassExpressions.englishLabelOf(ricoModel, relationClass).orElse(IriNames.localNameOf(relationClassIri)),
                    shape,
                    shape == RelationShape.DIRECTED ? iriTexts(sourceTypes) : List.of(),
                    shape == RelationShape.DIRECTED ? iriTexts(targetTypes) : List.of(),
                    shape == RelationShape.CONNECTING ? iriTexts(connectedTypes) : List.of(),
                    iriTextOrNull(equivalentProperty),
                    iriTextOrNull(inverseEquivalentProperty),
                    iriTextOrNull(roleProperty)));
        }
        relationClasses.sort(Comparator.comparing(RelationClassDto::localName));
        return List.copyOf(relationClasses);
    }

    private static Map<IRI, List<IRI>> directNamedSuperclassesByClass(Model model) {
        Map<IRI, List<IRI>> directSuperclassesByClass = new HashMap<>();
        for (Statement statement : model.filter(null, RDFS.SUBCLASSOF, null)) {
            if (statement.getSubject() instanceof IRI subclass && statement.getObject() instanceof IRI superclass) {
                directSuperclassesByClass.computeIfAbsent(subclass, absentClass -> new ArrayList<>()).add(superclass);
            }
        }
        return directSuperclassesByClass;
    }

    /** The transitive subclasses of a class, itself excluded, in a stable order. */
    private static Set<IRI> subclassesOf(IRI superclass, Map<IRI, List<IRI>> directSuperclassesByClass) {
        Map<IRI, List<IRI>> directSubclassesByClass = new HashMap<>();
        directSuperclassesByClass.forEach((subclass, superclasses) -> superclasses.forEach(directSuperclass ->
                directSubclassesByClass.computeIfAbsent(directSuperclass, absentClass -> new ArrayList<>()).add(subclass)));
        Set<IRI> subclasses = new LinkedHashSet<>();
        Deque<IRI> classesToVisit = new ArrayDeque<>(List.of(superclass));
        while (!classesToVisit.isEmpty()) {
            for (IRI subclass : directSubclassesByClass.getOrDefault(classesToVisit.pop(), List.of())) {
                if (!subclass.equals(superclass) && subclasses.add(subclass)) classesToVisit.add(subclass);
            }
        }
        return subclasses;
    }

    /** Class → restricted property → the named classes the restriction gives (from rdfs:subClassOf and owl:equivalentClass). */
    private static Map<IRI, Map<IRI, List<IRI>>> restrictedTypesByPropertyByClass(Model model) {
        Map<IRI, Map<IRI, List<IRI>>> restrictedTypesByPropertyByClass = new HashMap<>();
        List<Statement> classAxioms = new ArrayList<>(model.filter(null, RDFS.SUBCLASSOF, null));
        classAxioms.addAll(model.filter(null, OWL.EQUIVALENTCLASS, null));
        for (Statement classAxiom : classAxioms) {
            if (!(classAxiom.getSubject() instanceof IRI restrictedClass)) continue;
            if (!(classAxiom.getObject() instanceof Resource restriction)) continue;
            if (!model.contains(restriction, RDF.TYPE, OWL.RESTRICTION)) continue;
            Optional<IRI> restrictedProperty = OwlClassExpressions.firstIriObject(model, restriction, OWL.ONPROPERTY);
            if (restrictedProperty.isEmpty()) continue;
            Optional<Resource> restrictionClassExpression = OwlClassExpressions.firstResourceObject(model, restriction, OWL_ON_CLASS)
                    .or(() -> OwlClassExpressions.firstResourceObject(model, restriction, OWL.ALLVALUESFROM))
                    .or(() -> OwlClassExpressions.firstResourceObject(model, restriction, OWL.SOMEVALUESFROM));
            if (restrictionClassExpression.isEmpty()) continue;
            List<IRI> restrictedTypes = OwlClassExpressions.namedClassIrisOf(model, restrictionClassExpression.get());
            if (restrictedTypes.isEmpty()) continue;
            List<IRI> restrictedTypesOfProperty = restrictedTypesByPropertyByClass
                    .computeIfAbsent(restrictedClass, absentClass -> new HashMap<>())
                    .computeIfAbsent(restrictedProperty.get(), absentProperty -> new ArrayList<>());
            restrictedTypes.stream().filter(restrictedType -> !restrictedTypesOfProperty.contains(restrictedType)).forEach(restrictedTypesOfProperty::add);
        }
        return restrictedTypesByPropertyByClass;
    }

    /**
     * The types a restriction of the class gives to the property; when the class has none, those of the
     * nearest superclasses that have one (breadth first, the first level with any).
     */
    private static List<IRI> restrictedTypesOf(IRI relationClass, IRI restrictedProperty,
                                               Map<IRI, Map<IRI, List<IRI>>> restrictedTypesByPropertyByClass,
                                               Map<IRI, List<IRI>> directSuperclassesByClass) {
        Set<IRI> visitedClasses = new HashSet<>();
        List<IRI> classesOfLevel = List.of(relationClass);
        while (!classesOfLevel.isEmpty()) {
            List<IRI> restrictedTypesOfLevel = new ArrayList<>();
            List<IRI> classesOfNextLevel = new ArrayList<>();
            for (IRI classOfLevel : classesOfLevel) {
                if (!visitedClasses.add(classOfLevel)) continue;
                for (IRI restrictedType : restrictedTypesByPropertyByClass.getOrDefault(classOfLevel, Map.of()).getOrDefault(restrictedProperty, List.of())) {
                    if (!restrictedTypesOfLevel.contains(restrictedType)) restrictedTypesOfLevel.add(restrictedType);
                }
                classesOfNextLevel.addAll(directSuperclassesByClass.getOrDefault(classOfLevel, List.of()));
            }
            if (!restrictedTypesOfLevel.isEmpty()) return restrictedTypesOfLevel;
            classesOfLevel = classesOfNextLevel;
        }
        return List.of();
    }

    private static Map<IRI, IRI> rolePropertyByClass(Model model) {
        Map<IRI, IRI> rolePropertyByClass = new HashMap<>();
        for (Statement equivalence : model.filter(null, OWL.EQUIVALENTCLASS, null)) {
            if (!(equivalence.getSubject() instanceof IRI relationClass)) continue;
            if (!(equivalence.getObject() instanceof Resource restriction)) continue;
            boolean isSelfRestriction = model.filter(restriction, OWL_HAS_SELF, null).objects().stream()
                    .anyMatch(hasSelfValue -> hasSelfValue instanceof Literal literal && literal.booleanValue());
            if (!isSelfRestriction) continue;
            OwlClassExpressions.firstIriObject(model, restriction, OWL.ONPROPERTY)
                    .ifPresent(roleProperty -> rolePropertyByClass.put(relationClass, roleProperty));
        }
        return rolePropertyByClass;
    }

    /** Each property chain (the list of its named properties) → the property it defines. */
    private static Map<List<IRI>, IRI> directPropertyByChain(Model model) {
        Map<List<IRI>, IRI> directPropertyByChain = new HashMap<>();
        for (Statement chainAxiom : model.filter(null, OWL_PROPERTY_CHAIN_AXIOM, null)) {
            if (!(chainAxiom.getSubject() instanceof IRI directProperty)) continue;
            if (!(chainAxiom.getObject() instanceof Resource chainListHead)) continue;
            List<IRI> chainProperties = new ArrayList<>();
            for (Resource chainMember : OwlClassExpressions.readRdfCollection(model, chainListHead)) {
                if (chainMember instanceof IRI chainProperty) chainProperties.add(chainProperty);
            }
            directPropertyByChain.putIfAbsent(List.copyOf(chainProperties), directProperty);
        }
        return directPropertyByChain;
    }

    private static List<String> iriTexts(List<IRI> iris) {
        return iris.stream().map(IRI::stringValue).toList();
    }

    private static String iriTextOrNull(IRI iri) {
        return iri == null ? null : iri.stringValue();
    }
}
