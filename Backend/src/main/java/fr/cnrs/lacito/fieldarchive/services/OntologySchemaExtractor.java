package fr.cnrs.lacito.fieldarchive.services;

import fr.cnrs.lacito.fieldarchive.dtos.*;
import org.eclipse.rdf4j.model.*;
import org.eclipse.rdf4j.model.impl.SimpleValueFactory;
import org.eclipse.rdf4j.model.vocabulary.OWL;
import org.eclipse.rdf4j.model.vocabulary.RDF;
import org.eclipse.rdf4j.model.vocabulary.RDFS;
import org.eclipse.rdf4j.model.vocabulary.XSD;

import java.util.*;
import java.util.stream.Collectors;

public final class OntologySchemaExtractor {

    private static final ValueFactory VALUE_FACTORY = SimpleValueFactory.getInstance();

    private static final IRI OWL_MIN_QUALIFIED_CARDINALITY =
            VALUE_FACTORY.createIRI("http://www.w3.org/2002/07/owl#minQualifiedCardinality");
    private static final IRI OWL_MAX_QUALIFIED_CARDINALITY =
            VALUE_FACTORY.createIRI("http://www.w3.org/2002/07/owl#maxQualifiedCardinality");
    private static final IRI OWL_QUALIFIED_CARDINALITY =
            VALUE_FACTORY.createIRI("http://www.w3.org/2002/07/owl#qualifiedCardinality");
    private static final IRI OWL_ON_CLASS =
            VALUE_FACTORY.createIRI("http://www.w3.org/2002/07/owl#onClass");

    private static final Map<String, DatatypeCategory> DATATYPE_CATEGORY_BY_XSD_IRI = buildDatatypeCategoryByXsdIri();

    private OntologySchemaExtractor() {}

    public static OntologySchemaDto extractOntologySchema(Model model, String normalizedNamespace) {
        List<OntologyTypeDto> types = extractTypes(model, normalizedNamespace);
        List<OntologyPropertyDto> propertyDefinitions = extractProperties(model, normalizedNamespace);
        Map<String, List<String>> superclassIrisByClassIri = extractSuperclassIrisByClassIri(model, normalizedNamespace);
        return new OntologySchemaDto(types, propertyDefinitions, superclassIrisByClassIri);
    }

    // ================= TYPES =================

    private static List<OntologyTypeDto> extractTypes(Model model, String normalizedNamespace) {
        Set<Resource> classSubjects = new LinkedHashSet<>();
        classSubjects.addAll(model.filter(null, RDF.TYPE, OWL.CLASS).subjects());
        classSubjects.addAll(model.filter(null, RDF.TYPE, RDFS.CLASS).subjects());

        List<OntologyTypeDto> types = new ArrayList<>();
        for (Resource classSubject : classSubjects) {
            if (!(classSubject instanceof IRI classIri)) continue;
            if (normalizedNamespace != null && !classIri.stringValue().startsWith(normalizedNamespace)) continue;

            String label = firstEnglishOrFrenchLabel(model, classIri).orElse(localNameOf(classIri.stringValue()));
            types.add(new OntologyTypeDto(classIri.stringValue(), localNameOf(classIri.stringValue()), label));
        }
        return types;
    }

    // ================= PROPERTIES =================

    private static List<OntologyPropertyDto> extractProperties(Model model, String normalizedNamespace) {

        Map<IRI, PropertyKind> propertyKinds = new LinkedHashMap<>();
        model.filter(null, RDF.TYPE, OWL.OBJECTPROPERTY).subjects().forEach(subject -> {
            if (subject instanceof IRI iri) propertyKinds.put(iri, PropertyKind.OBJECT_PROPERTY);
        });
        model.filter(null, RDF.TYPE, OWL.DATATYPEPROPERTY).subjects().forEach(subject -> {
            if (subject instanceof IRI iri) propertyKinds.put(iri, PropertyKind.DATA_PROPERTY);
        });
        // rdf:Property "brut" (ex. FOAF) : le genre sera déduit du range
        model.filter(null, RDF.TYPE, RDF.PROPERTY).subjects().forEach(subject -> {
            if (subject instanceof IRI iri) propertyKinds.putIfAbsent(iri, PropertyKind.UNKNOWN);
        });

        Set<IRI> functionalProperties = model.filter(null, RDF.TYPE, OWL.FUNCTIONALPROPERTY).subjects().stream()
                .filter(subject -> subject instanceof IRI)
                .map(subject -> (IRI) subject)
                .collect(Collectors.toSet());

        Map<PropertyAndDomainKey, CardinalityDto> cardinalityByPropertyAndDomain = new LinkedHashMap<>();
        Map<PropertyAndDomainKey, List<IRI>> rangeOverrideByPropertyAndDomain = new LinkedHashMap<>();
        collectRestrictions(model, cardinalityByPropertyAndDomain, rangeOverrideByPropertyAndDomain);

        List<OntologyPropertyDto> propertyDefinitions = new ArrayList<>();

        for (Map.Entry<IRI, PropertyKind> propertyKindEntry : propertyKinds.entrySet()) {
            IRI propertyIri = propertyKindEntry.getKey();
            if (normalizedNamespace != null && !propertyIri.stringValue().startsWith(normalizedNamespace)) continue;

            PropertyKind kind = propertyKindEntry.getValue();

            List<IRI> domainIris = model.filter(propertyIri, RDFS.DOMAIN, null).objects().stream()
                    .filter(value -> value instanceof IRI).map(value -> (IRI) value).collect(Collectors.toList());

            // Range(s): resolve plain IRI ranges AND owl:unionOf ranges into a flat list
            List<IRI> declaredRangeIris = new ArrayList<>();
            for (Value value : model.filter(propertyIri, RDFS.RANGE, null).objects()) {
                if (value instanceof Resource rangeNode) {
                    declaredRangeIris.addAll(resolveRangeIris(model, rangeNode));
                }
            }
            IRI firstDeclaredRangeIri = declaredRangeIris.isEmpty() ? null : declaredRangeIris.get(0);

            if (kind == PropertyKind.UNKNOWN) {
                kind = (firstDeclaredRangeIri != null && isDatatype(firstDeclaredRangeIri))
                        ? PropertyKind.DATA_PROPERTY : PropertyKind.OBJECT_PROPERTY;
            }

            boolean isFunctional = functionalProperties.contains(propertyIri);
            String label = firstEnglishOrFrenchLabel(model, propertyIri).orElse(localNameOf(propertyIri.stringValue()));

            List<PropertyAndDomainKey> restrictionKeysOfProperty = cardinalityByPropertyAndDomain.keySet().stream()
                    .filter(restrictionKey -> restrictionKey.property().equals(propertyIri))
                    .collect(Collectors.toList());

            Set<IRI> domainClassesOfProperty = new LinkedHashSet<>(domainIris);
            restrictionKeysOfProperty.forEach(restrictionKey -> domainClassesOfProperty.add(restrictionKey.domainClass()));
            if (domainClassesOfProperty.isEmpty()) domainClassesOfProperty.add(null);

            for (IRI domainClass : domainClassesOfProperty) {
                OntologyPropertyDto propertyDefinition = new OntologyPropertyDto();
                propertyDefinition.setIri(propertyIri.stringValue());
                propertyDefinition.setLocalName(localNameOf(propertyIri.stringValue()));
                propertyDefinition.setLabel(label);
                propertyDefinition.setKind(kind);

                if (domainClass != null) {
                    propertyDefinition.setDomainIri(domainClass.stringValue());
                    propertyDefinition.setDomainLocalName(localNameOf(domainClass.stringValue()));
                }

                PropertyAndDomainKey propertyAndDomainKey = domainClass != null ? new PropertyAndDomainKey(propertyIri, domainClass) : null;
                List<IRI> effectiveRangeIris = (propertyAndDomainKey != null && rangeOverrideByPropertyAndDomain.containsKey(propertyAndDomainKey))
                        ? rangeOverrideByPropertyAndDomain.get(propertyAndDomainKey) : declaredRangeIris;

                if (kind == PropertyKind.OBJECT_PROPERTY) {
                    List<RangeTypeDto> rangeTypes = effectiveRangeIris.stream()
                            .map(rangeIri -> new RangeTypeDto(rangeIri.stringValue(), localNameOf(rangeIri.stringValue())))
                            .collect(Collectors.toList());
                    propertyDefinition.setRangeTypes(rangeTypes);
                } else if (kind == PropertyKind.DATA_PROPERTY) {
                    IRI effectiveRangeIri = effectiveRangeIris.isEmpty() ? null : effectiveRangeIris.get(0);
                    applyDatatype(propertyDefinition, effectiveRangeIri);
                }

                CardinalityDto cardinality = new CardinalityDto();
                if (isFunctional) cardinality.setMax(1);

                if (propertyAndDomainKey != null && cardinalityByPropertyAndDomain.containsKey(propertyAndDomainKey)) {
                    CardinalityDto cardinalityFromRestriction = cardinalityByPropertyAndDomain.get(propertyAndDomainKey);
                    if (cardinalityFromRestriction.getMin() != null) cardinality.setMin(cardinalityFromRestriction.getMin());
                    if (cardinalityFromRestriction.getMax() != null
                            && (cardinality.getMax() == null || cardinalityFromRestriction.getMax() < cardinality.getMax())) {
                        cardinality.setMax(cardinalityFromRestriction.getMax());
                    }
                }
                propertyDefinition.setCardinality(cardinality);
                propertyDefinitions.add(propertyDefinition);
            }
        }

        propertyDefinitions.sort(Comparator.comparing(OntologyPropertyDto::getLocalName)
                .thenComparing(definition -> Optional.ofNullable(definition.getDomainLocalName()).orElse("")));
        return propertyDefinitions;
    }

    // ================= RESTRICTIONS (owl:Restriction) =================

    private static void collectRestrictions(Model model,
                                            Map<PropertyAndDomainKey, CardinalityDto> cardinalityByPropertyAndDomain,
                                            Map<PropertyAndDomainKey, List<IRI>> rangeOverrideByPropertyAndDomain) {

        Set<Statement> subclassOrEquivalentStatements = new LinkedHashSet<>();
        subclassOrEquivalentStatements.addAll(model.filter(null, RDFS.SUBCLASSOF, null));
        subclassOrEquivalentStatements.addAll(model.filter(null, OWL.EQUIVALENTCLASS, null));

        for (Statement statement : subclassOrEquivalentStatements) {
            if (!(statement.getSubject() instanceof IRI restrictedClass)) continue;
            if (!(statement.getObject() instanceof Resource restriction)) continue;
            if (!model.contains(restriction, RDF.TYPE, OWL.RESTRICTION)) continue;

            IRI onProperty = firstIriObject(model, restriction, OWL.ONPROPERTY);
            if (onProperty == null) continue;

            PropertyAndDomainKey propertyAndDomainKey = new PropertyAndDomainKey(onProperty, restrictedClass);
            CardinalityDto cardinality = cardinalityByPropertyAndDomain.computeIfAbsent(propertyAndDomainKey, absentKey -> new CardinalityDto());

            applyMinimumOrMaximumCardinality(model, restriction, OWL.MINCARDINALITY, cardinality, true);
            applyMinimumOrMaximumCardinality(model, restriction, OWL.MAXCARDINALITY, cardinality, false);
            applyExactCardinality(model, restriction, OWL.CARDINALITY, cardinality);

            applyMinimumOrMaximumCardinality(model, restriction, OWL_MIN_QUALIFIED_CARDINALITY, cardinality, true);
            applyMinimumOrMaximumCardinality(model, restriction, OWL_MAX_QUALIFIED_CARDINALITY, cardinality, false);
            applyExactCardinality(model, restriction, OWL_QUALIFIED_CARDINALITY, cardinality);

            // onClass / allValuesFrom may itself be a union -> resolve to a list
            List<IRI> onClassRanges = new ArrayList<>();
            Resource onClassNode = firstResourceObject(model, restriction, OWL_ON_CLASS);
            if (onClassNode == null) onClassNode = firstResourceObject(model, restriction, OWL.ALLVALUESFROM);
            if (onClassNode != null) onClassRanges.addAll(resolveRangeIris(model, onClassNode));
            if (!onClassRanges.isEmpty()) rangeOverrideByPropertyAndDomain.put(propertyAndDomainKey, onClassRanges);
        }
    }

    private static void applyMinimumOrMaximumCardinality(Model model, Resource restriction, IRI predicate,
                                         CardinalityDto cardinality, boolean isMinimum) {
        model.filter(restriction, predicate, null).objects().stream()
                .filter(cardinalityValue -> cardinalityValue instanceof Literal).map(cardinalityValue -> (Literal) cardinalityValue).findFirst()
                .ifPresent(literal -> {
                    try {
                        int cardinalityValue = Integer.parseInt(literal.getLabel());
                        if (isMinimum) cardinality.setMin(cardinalityValue); else cardinality.setMax(cardinalityValue);
                    } catch (NumberFormatException ignored) {}
                });
    }

    private static void applyExactCardinality(Model model, Resource restriction, IRI predicate,
                                              CardinalityDto cardinality) {
        model.filter(restriction, predicate, null).objects().stream()
                .filter(cardinalityValue -> cardinalityValue instanceof Literal).map(cardinalityValue -> (Literal) cardinalityValue).findFirst()
                .ifPresent(literal -> {
                    try {
                        int cardinalityValue = Integer.parseInt(literal.getLabel());
                        cardinality.setMin(cardinalityValue);
                        cardinality.setMax(cardinalityValue);
                    } catch (NumberFormatException ignored) {}
                });
    }

    // ================= RANGE / UNION RESOLUTION =================

    /**
     * Resolves a range node into a flat list of IRIs.
     * - Plain IRI -> singleton list.
     * - Blank node owl:Class with owl:unionOf -> walks the RDF collection,
     *   flattening nested unions.
     * - Anything else -> empty list.
     */
    private static List<IRI> resolveRangeIris(Model model, Resource rangeNode) {
        Optional<Resource> unionListHead = model.filter(rangeNode, OWL.UNIONOF, null).objects().stream()
                .filter(v -> v instanceof Resource).map(v -> (Resource) v).findFirst();

        if (unionListHead.isPresent()) {
            List<IRI> result = new ArrayList<>();
            for (Resource member : readRdfCollection(model, unionListHead.get())) {
                result.addAll(resolveRangeIris(model, member)); // flatten nested unions
            }
            return result;
        }

        if (rangeNode instanceof IRI iri) {
            return Collections.singletonList(iri);
        }
        return Collections.emptyList();
    }

    /** Reads an rdf:List (rdf:first/rdf:rest/rdf:nil) into an ordered list of its member resources. */
    private static List<Resource> readRdfCollection(Model model, Resource listHead) {
        List<Resource> items = new ArrayList<>();
        Resource current = listHead;
        Set<Resource> visited = new HashSet<>(); // guard against malformed cyclic lists
        while (current != null && !current.equals(RDF.NIL) && visited.add(current)) {
            model.filter(current, RDF.FIRST, null).objects().stream()
                    .filter(v -> v instanceof Resource).map(v -> (Resource) v).findFirst()
                    .ifPresent(items::add);

            current = model.filter(current, RDF.REST, null).objects().stream()
                    .filter(v -> v instanceof Resource).map(v -> (Resource) v).findFirst()
                    .orElse(null);
        }
        return items;
    }

    // ================= DATATYPES =================

    private static void applyDatatype(OntologyPropertyDto propertyDefinition, IRI datatypeIri) {
        if (datatypeIri == null) {
            propertyDefinition.setDatatypeCategory(DatatypeCategory.LITERAL);
            return;
        }
        String datatypeIriText = datatypeIri.stringValue();

        if (datatypeIriText.equals(RDF.LANGSTRING.stringValue())) {
            propertyDefinition.setDatatypeCategory(DatatypeCategory.STRING);
            propertyDefinition.setLanguage("*");
            propertyDefinition.setDatatypeIri(datatypeIriText);
            return;
        }
        if (datatypeIriText.equals(RDFS.LITERAL.stringValue())) {
            propertyDefinition.setDatatypeCategory(DatatypeCategory.LITERAL);
            propertyDefinition.setDatatypeIri(datatypeIriText);
            return;
        }

        propertyDefinition.setDatatypeIri(datatypeIriText);
        propertyDefinition.setDatatypeCategory(DATATYPE_CATEGORY_BY_XSD_IRI.getOrDefault(datatypeIriText, DatatypeCategory.LITERAL));
    }

    private static boolean isDatatype(IRI rangeIri) {
        String rangeIriText = rangeIri.stringValue();
        return rangeIriText.startsWith(XSD.NAMESPACE)
                || rangeIriText.equals(RDFS.LITERAL.stringValue())
                || rangeIriText.equals(RDF.LANGSTRING.stringValue());
    }

    private static Map<String, DatatypeCategory> buildDatatypeCategoryByXsdIri() {
        Map<String, DatatypeCategory> datatypeCategoryByXsdIri = new HashMap<>();
        putDatatypeCategory(datatypeCategoryByXsdIri, DatatypeCategory.STRING, "string");
        putDatatypeCategory(datatypeCategoryByXsdIri, DatatypeCategory.BOOLEAN, "boolean");
        putDatatypeCategory(datatypeCategoryByXsdIri, DatatypeCategory.INTEGER,
                "integer", "int", "long", "short", "byte",
                "positiveInteger", "nonNegativeInteger", "negativeInteger", "nonPositiveInteger",
                "unsignedInt", "unsignedLong", "unsignedShort", "unsignedByte");
        putDatatypeCategory(datatypeCategoryByXsdIri, DatatypeCategory.DECIMAL, "decimal");
        putDatatypeCategory(datatypeCategoryByXsdIri, DatatypeCategory.FLOAT, "float", "double");
        putDatatypeCategory(datatypeCategoryByXsdIri, DatatypeCategory.DATETIME,
                "date", "time", "dateTime", "dateTimeStamp",
                "gYear", "gMonth", "gDay", "gYearMonth", "gMonthDay",
                "duration", "yearMonthDuration", "dayTimeDuration");
        putDatatypeCategory(datatypeCategoryByXsdIri, DatatypeCategory.BINARY, "hexBinary", "base64Binary");
        putDatatypeCategory(datatypeCategoryByXsdIri, DatatypeCategory.URI, "anyURI");
        return datatypeCategoryByXsdIri;
    }

    private static void putDatatypeCategory(Map<String, DatatypeCategory> datatypeCategoryByXsdIri, DatatypeCategory category, String... localNames) {
        for (String xsdLocalName : localNames) datatypeCategoryByXsdIri.put(XSD.NAMESPACE + xsdLocalName, category);
    }

    // ================= UTILITAIRES =================

    private static IRI firstIriObject(Model model, Resource subject, IRI predicate) {
        return model.filter(subject, predicate, null).objects().stream()
                .filter(v -> v instanceof IRI).map(v -> (IRI) v).findFirst().orElse(null);
    }

    private static Resource firstResourceObject(Model model, Resource subject, IRI predicate) {
        return model.filter(subject, predicate, null).objects().stream()
                .filter(v -> v instanceof Resource).map(v -> (Resource) v).findFirst().orElse(null);
    }

    private static Optional<String> firstEnglishOrFrenchLabel(Model model, IRI subject) {
        return model.filter(subject, RDFS.LABEL, null).objects().stream()
                .filter(v -> v instanceof Literal).map(v -> (Literal) v)
                .filter(lit -> {
                    String lang = lit.getLanguage().orElse("");
                    return lang.isEmpty() || lang.equals("en") || lang.equals("fr");
                })
                .map(Literal::getLabel).findFirst();
    }

    private static String localNameOf(String iri) {
        if (iri.contains("#")) return iri.substring(iri.indexOf('#') + 1);
        int lastSlash = iri.lastIndexOf('/');
        return (lastSlash != -1) ? iri.substring(lastSlash + 1) : iri;
    }
    // ================= CLASS HIERARCHY =================

    /**
     * Builds a map: class URI -> list of its direct superclass URIs (rdfs:subClassOf),
     * restricted to plain named classes (blank-node owl:Restriction objects are ignored).
     */
    private static Map<String, List<String>> extractSuperclassIrisByClassIri(Model model, String normalizedNamespace) {
        Map<String, List<String>> superclassIrisByClassIri = new LinkedHashMap<>();

        for (Statement statement : model.filter(null, RDFS.SUBCLASSOF, null)) {
            if (!(statement.getSubject() instanceof IRI classIri)) continue;
            if (!(statement.getObject() instanceof IRI superclassIri)) continue; // skips owl:Restriction blank nodes

            if (normalizedNamespace != null && !classIri.stringValue().startsWith(normalizedNamespace)) continue;

            superclassIrisByClassIri.computeIfAbsent(classIri.stringValue(), k -> new ArrayList<>())
                    .add(superclassIri.stringValue());
        }

        return superclassIrisByClassIri;
    }

    private record PropertyAndDomainKey(IRI property, IRI domainClass) {}
}