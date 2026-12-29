package fr.cnrs.lacito.fieldarchive.services;

import fr.cnrs.lacito.fieldarchive.core.IriNames;
import fr.cnrs.lacito.fieldarchive.core.LiteralDatatypes;
import fr.cnrs.lacito.fieldarchive.core.PremisTerms;
import fr.cnrs.lacito.fieldarchive.utils.NaturalOrder;
import fr.cnrs.lacito.fieldarchive.dtos.ValueKind;

import fr.cnrs.lacito.fieldarchive.dtos.DataSourceKind;

import fr.cnrs.lacito.fieldarchive.core.ProjectContext;
import fr.cnrs.lacito.fieldarchive.core.NamedGraphs;
import fr.cnrs.lacito.fieldarchive.core.RdfNamespaces;
import fr.cnrs.lacito.fieldarchive.dtos.*;
import fr.cnrs.lacito.fieldarchive.dtos.*;
import fr.cnrs.lacito.fieldarchive.exception.BadRequestException;
import fr.cnrs.lacito.fieldarchive.exception.ConflictException;
import fr.cnrs.lacito.fieldarchive.exception.NotFoundException;
import fr.cnrs.lacito.fieldarchive.services.files.DefinedFolderStore;
import fr.cnrs.lacito.fieldarchive.services.files.FileEntityCleaner;
import fr.cnrs.lacito.fieldarchive.services.files.RecordedGraphWriter;
import org.eclipse.rdf4j.model.*;
import org.eclipse.rdf4j.model.impl.SimpleValueFactory;
import org.eclipse.rdf4j.model.vocabulary.RDF;
import org.eclipse.rdf4j.model.vocabulary.RDFS;
import org.eclipse.rdf4j.model.vocabulary.XSD;
import org.eclipse.rdf4j.query.BindingSet;
import org.eclipse.rdf4j.query.QueryLanguage;
import org.eclipse.rdf4j.query.TupleQuery;
import org.eclipse.rdf4j.query.TupleQueryResult;
import org.eclipse.rdf4j.repository.RepositoryConnection;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import fr.cnrs.lacito.fieldarchive.core.ProjectDataChangedEvent;
import fr.cnrs.lacito.fieldarchive.utils.TextNormalizer;

import java.util.*;

@Service
public class RdfEntityService {

    private static final ValueFactory VALUE_FACTORY = SimpleValueFactory.getInstance();
    /** A BCP 47 language tag, as RDF accepts it: letters, then subtags of letters or digits (fr, en-GB, fr-CA). */
    private static final java.util.regex.Pattern LANGUAGE_TAG = java.util.regex.Pattern.compile("^[A-Za-z]{1,8}(?:-[A-Za-z0-9]{1,8})*$");

    private final ProjectService projectService;
    private final DataSourceService dataSourceService;
    private final OntologyService ontologyService;
    private final InternalDataBookkeeping internalDataBookkeeping;
    private final ApplicationEventPublisher applicationEventPublisher;

    /**
     * Properties read, in this order, to name an entity. The single source of truth for
     * {@link #displayNameOf}, the label search and the natural-language agent's prompt.
     */
    public static final List<String> NAME_PREDICATES = List.of(
            RdfNamespaces.RICO_NAMESPACE + "name",
            RdfNamespaces.RICO_NAMESPACE + "title",
            "http://www.w3.org/2000/01/rdf-schema#label",
            "http://purl.org/dc/terms/title",
            "http://xmlns.com/foaf/0.1/name"
    );

    public RdfEntityService(ProjectService projectService, DataSourceService dataSourceService, OntologyService ontologyService,
                            InternalDataBookkeeping internalDataBookkeeping, ApplicationEventPublisher applicationEventPublisher) {
        this.projectService = projectService;
        this.dataSourceService = dataSourceService;
        this.ontologyService = ontologyService;
        this.internalDataBookkeeping = internalDataBookkeeping;
        this.applicationEventPublisher = applicationEventPublisher;
    }
    private IRI internalGraph() {
        return dataSourceService.internalDataSourceGraphIri();
    }

    /** The standard prefixes, plus {@code app} and {@code ric} (the RiC-O prefix earlier clients send). */
    private static final Map<String, String> NAMESPACE_BY_CURIE_PREFIX = namespaceByCuriePrefix();

    private static Map<String, String> namespaceByCuriePrefix() {
        Map<String, String> namespaceByCuriePrefix = new LinkedHashMap<>(RdfNamespaces.STANDARD_NAMESPACE_BY_PREFIX);
        namespaceByCuriePrefix.put("app", RdfNamespaces.APP_NAMESPACE);
        namespaceByCuriePrefix.put("ric", RdfNamespaces.RICO_NAMESPACE);
        return Map.copyOf(namespaceByCuriePrefix);
    }

    private IRI mintEntityIri(String typeIriOrCurie, String entityUuid) {
        String typeIri = expandCurieToIri(typeIriOrCurie);
        String typeLocalName = IriNames.localNameOf(typeIri);
        ProjectDto openProject = this.projectService.getOpenProject();
        return VALUE_FACTORY.createIRI(openProject.iriPrefix + '/' + typeLocalName +'/' + entityUuid);
    }

    /** A new entity IRI, {@code <project prefix>/<typeLocalName>/<uuid>}, the scheme used for every created entity. */
    public IRI mintNewEntityIri(String typeIri) {
        requireProjectOpen();
        return mintEntityIri(typeIri, UUID.randomUUID().toString());
    }

    private void requireProjectOpen() {
        if (!ProjectContext.isProjectOpen()) throw new BadRequestException("No project is open.");
    }

    private String expandCurieToIri(String iriOrCurie) {
        if (iriOrCurie == null || iriOrCurie.isBlank()) {
            throw new BadRequestException("The IRI or CURIE is empty.");
        }
        String trimmed = iriOrCurie.trim();
        if (trimmed.startsWith("http://") || trimmed.startsWith("https://") || trimmed.startsWith("urn:")) return trimmed;

        int colonIndex = trimmed.indexOf(':');
        if (colonIndex <= 0) throw new BadRequestException("Invalid CURIE: " + trimmed);

        String curiePrefix = trimmed.substring(0, colonIndex);
        String localName = trimmed.substring(colonIndex + 1);
        String namespace = NAMESPACE_BY_CURIE_PREFIX.get(curiePrefix);
        if (namespace == null) throw new BadRequestException("Unknown prefix: " + curiePrefix);

        return namespace + localName;
    }

    private boolean isInternalEntity(RepositoryConnection connection, IRI entity) {
        // An entity with at least one statement in the internal graph is internal (editable)
        IRI internalGraph = internalGraph();

        try (var statements = connection.getStatements(entity, null, null, internalGraph)) {
            return statements.hasNext();
        }
    }

    private List<String> readTypeIris(RepositoryConnection connection, IRI entity) {
        List<String> typeIris = new ArrayList<>();
        try (var statements = connection.getStatements(entity, RDF.TYPE, null)) {
            while (statements.hasNext()) {
                Value object = statements.next().getObject();
                if (object.isIRI()) typeIris.add(object.stringValue());
            }
        }
        return typeIris;
    }

    /** The display name of an entity (see {@link #NAME_PREDICATES}); package-private for the services that list entities. */
    public String displayNameOf(RepositoryConnection connection, IRI entity) {

        // 0-4) rico:name (TOP PRIORITY), rico:title, rdfs:label, dcterms:title, foaf:name
        for (String labelPredicate : NAME_PREDICATES) {
            try (var statements = connection.getStatements(entity, VALUE_FACTORY.createIRI(labelPredicate), null)) {
                if (statements.hasNext()) return statements.next().getObject().stringValue();
            }
        }

        // 5) a file and a storage location have no name: the file name, the relative path
        String fileNameOrPath = fileNameOrPathOrEmptyOf(connection, entity);
        if (!fileNameOrPath.isEmpty()) return fileNameOrPath;

        // 6) a relation entity has no name: its linked entities ("Session 3 → Abigael Kelele", "Cleo — Hugo")
        Optional<String> relationDisplayName = relationDisplayNameOf(connection, entity);
        if (relationDisplayName.isPresent()) return relationDisplayName.get();

        // 7) fallback: ANY literal except dates
        try (var statements = connection.getStatements(entity, null, null)) {
            while (statements.hasNext()) {
                Statement statement = statements.next();
                if (isInProjectPropertyGraph(statement)) continue;
                Value object = statement.getObject();
                if (object.isLiteral() && !(object instanceof Literal literal && literal.getDatatype().equals(XSD.DATETIME))) {
                    return object.stringValue();
                }
            }
        }

        // 8) final fallback
        return entity.stringValue();
    }

    /**
     * The absolute path and the settings of the defined folders are in the project property graph, with the IRI of the
     * folder as subject: they are never read as values of the entity (the path can reveal a user name).
     */
    private static boolean isInProjectPropertyGraph(Statement statement) {
        return statement.getContext() != null
                && statement.getContext().equals(ProjectService.projectPropertyGraphCtx(ProjectContext.getOpenProjectName(), VALUE_FACTORY));
    }

    /** The original name of a {@code premis:File}, the path of a {@code premis:StorageLocation}; "" for any other entity. */
    private static String fileNameOrPathOrEmptyOf(RepositoryConnection connection, IRI entity) {
        try (var statements = connection.getStatements(entity, PremisTerms.ORIGINAL_NAME, null)) {
            if (statements.hasNext()) return statements.next().getObject().stringValue();
        }
        if (!connection.hasStatement(entity, RDF.TYPE, PremisTerms.STORAGE_LOCATION, false)) return "";
        try (var statements = connection.getStatements(entity, PremisTerms.VALUE, null)) {
            for (Statement statement : statements) {
                if (!isInProjectPropertyGraph(statement)) return statement.getObject().stringValue();
            }
        }
        return "";
    }

    /**
     * The display name of a relation entity, from the names of the entities it links: "source → target"
     * (several joined by ", "), or the connected entities joined by " — "; empty when it links nothing.
     * The linked entities are named by {@link #NAME_PREDICATES} only (no recursion), else by their IRI.
     */
    private Optional<String> relationDisplayNameOf(RepositoryConnection connection, IRI entity) {
        List<IRI> sources = RelationLinks.sourcesOf(connection, entity);
        List<IRI> targets = RelationLinks.targetsOf(connection, entity);
        if (!sources.isEmpty() && !targets.isEmpty()) {
            return Optional.of(namesOrIrisOf(connection, sources, ", ") + " → " + namesOrIrisOf(connection, targets, ", "));
        }
        List<IRI> connectedEntities = RelationLinks.connectedEntitiesOf(connection, entity);
        if (!connectedEntities.isEmpty()) return Optional.of(namesOrIrisOf(connection, connectedEntities, " — "));
        return Optional.empty();
    }

    private String namesOrIrisOf(RepositoryConnection connection, List<IRI> entities, String separator) {
        return entities.stream()
                .map(linkedEntity -> {
                    String name = namePredicateValueOrEmptyOf(connection, linkedEntity);
                    return name.isEmpty() ? linkedEntity.stringValue() : name;
                })
                .collect(java.util.stream.Collectors.joining(separator));
    }

    private String readModifiedAt(RepositoryConnection connection, IRI entity) {
        IRI dctermsModified = VALUE_FACTORY.createIRI("http://purl.org/dc/terms/modified");

        try (var statements = connection.getStatements(entity, dctermsModified, null)) {
            if (statements.hasNext()) {
                Value object = statements.next().getObject();
                if (object.isLiteral()) {
                    return object.stringValue();
                }
            }
        }
        return null;
    }

    private String readCreatedAt(RepositoryConnection connection, IRI entity) {
        IRI dctermsCreated = VALUE_FACTORY.createIRI("http://purl.org/dc/terms/created");

        try (var statements = connection.getStatements(entity, dctermsCreated, null)) {
            if (statements.hasNext()) {
                Value object = statements.next().getObject();
                if (object.isLiteral()) {
                    return object.stringValue();
                }
            }
        }
        return null;
    }

    // =========================
    //  CREATE
    // =========================
    public EntityDto createEntity(CreateEntityRequest request) {
        requireProjectOpen();
        if (request == null) throw new BadRequestException("Body is missing.");
        if (request.types == null || request.types.isEmpty()) {
            throw new BadRequestException("Entity type is mandatory (at least one)");
        }
        for (EntityTypeDto entityType : request.types) {
            if (entityType == null || entityType.iri == null || entityType.iri.isBlank()) {
                throw new BadRequestException("Each entity type must have a non-empty iri");
            }
        }

        String entityUuid = UUID.randomUUID().toString();
        IRI entity = mintEntityIri(request.types.get(0).iri, entityUuid);

        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            connection.begin();
            IRI internalGraph = internalGraph();

            // rdf:type
            for (EntityTypeDto entityType : request.types) {
                IRI typeIri = VALUE_FACTORY.createIRI(expandCurieToIri(entityType.iri));
                connection.add(entity, RDF.TYPE, typeIri, internalGraph);
            }

            IRI dctermsCreated = VALUE_FACTORY.createIRI("http://purl.org/dc/terms/created");
            Literal createdAt = InternalDataBookkeeping.nowLiteral();
            connection.add(entity, dctermsCreated, createdAt, internalGraph);

            // properties (the bookkeeping dates are the application's: never taken from the request)
            if (request.properties != null) {
                for (EntityPropertyDto property : request.properties) {
                    if (property != null && isBookkeepingPredicate(property.predicateIri)) continue;
                    if (property != null && isReadOnlyPredicateOfTypes(property.predicateIri,
                            request.types.stream().map(entityType -> expandCurieToIri(entityType.iri)).toList())) continue;
                    addPropertyValues(connection, entity, property);
                }
            }
            internalDataBookkeeping.refreshInternalDataSourceModifiedDate(connection);
            connection.commit();
        }
        applicationEventPublisher.publishEvent(new ProjectDataChangedEvent(ProjectContext.getOpenProjectName()));

        return getEntity(entity);
    }

    private void addInternalType(RepositoryConnection connection, IRI entity, String typeIriOrCurie){
        if (typeIriOrCurie == null) return ;
        IRI internalGraph = internalGraph();
        IRI typeIri = VALUE_FACTORY.createIRI(expandCurieToIri(typeIriOrCurie));
        connection.add(entity, RDF.TYPE, typeIri, internalGraph);
    }

    /** dcterms:created or dcterms:modified (as an IRI or a CURIE): maintained by {@link InternalDataBookkeeping}. */
    private boolean isBookkeepingPredicate(String predicateIriOrCurie) {
        if (predicateIriOrCurie == null || predicateIriOrCurie.isBlank()) return false;
        String predicateIri = expandCurieToIri(predicateIriOrCurie);
        return InternalDataBookkeeping.DCTERMS_CREATED.equals(predicateIri) || InternalDataBookkeeping.DCTERMS_MODIFIED.equals(predicateIri);
    }

    /**
     * The files an Instantiation includes and the path of a storage location: written by the Files page, ignored in the
     * entity requests, as the bookkeeping dates are. Saving an Instantiation would otherwise remove the files that the
     * editor has not loaded ({@link #PAGED_PREDICATES}).
     */
    private boolean isReadOnlyPredicateOfTypes(String predicateIriOrCurie, Collection<String> typeIris) {
        if (predicateIriOrCurie == null || predicateIriOrCurie.isBlank()) return false;
        return ontologyService.isReadOnlyPropertyOfTypes(expandCurieToIri(predicateIriOrCurie), typeIris);
    }

    private void addPropertyValues(RepositoryConnection connection, IRI entity, EntityPropertyDto property) {
        if (property == null) return;
        if (property.predicateIri == null || property.predicateIri.isBlank()) {
            throw new BadRequestException("Predicate is mandatory!");
        }
        if (property.values == null || property.values.isEmpty()) {
            throw new BadRequestException("At least one value is mandatory for predicate: " + property.predicateIri);
        }

        IRI internalGraph = internalGraph();
        IRI predicate = VALUE_FACTORY.createIRI(expandCurieToIri(property.predicateIri));

        for (EntityPropertyValueDto value : property.values) {
            if (value == null) continue;
            // each value has its own kind (a property may hold literals and IRIs); the property's is the default
            ValueKind valueKind = value.valueKind != null ? value.valueKind : property.valueKind;
            if (valueKind == null) {
                throw new BadRequestException("The value kind (LITERAL or IRI) is mandatory, on the value or on its predicate: " + property.predicateIri);
            }
            addValue(connection, entity, predicate, internalGraph, valueKind, value);
        }
    }

    private void addValue(RepositoryConnection connection, IRI entity, IRI predicate, IRI graph, ValueKind valueKind, EntityPropertyValueDto value) {
        if (value == null) return;

        if (valueKind == ValueKind.IRI) {
            if (value.value == null || value.value.isBlank()) throw new BadRequestException("A value is required for valueKind=IRI.");
            IRI objectIri = VALUE_FACTORY.createIRI(expandCurieToIri(value.value));
            connection.add(entity, predicate, objectIri, graph);
            return;
        }

        if (valueKind != ValueKind.LITERAL) {
            throw new BadRequestException("Invalid valueKind: " + valueKind);
        }

        if (value.value == null) throw new BadRequestException("A value is required for valueKind=LITERAL.");

        Literal literal;
        String datatypeIri = value.datatype == null || value.datatype.isBlank() ? null : expandCurieToIri(value.datatype.trim());
        if (value.languageTag != null && !value.languageTag.isBlank()) {
            String languageTag = value.languageTag.trim();
            if (!LANGUAGE_TAG.matcher(languageTag).matches()) {
                throw new BadRequestException("\"" + languageTag + "\" is not a valid language tag (e.g. fr, en, fr-CA).");
            }
            literal = VALUE_FACTORY.createLiteral(value.value, languageTag);
        } else if (!LiteralDatatypes.isUntypedDatatypeIri(datatypeIri)) {
            // the backend is the authority on the lexical form: the editor's check is only for comfort
            LiteralDatatypes.problemOfLexicalForm(value.value, datatypeIri).ifPresent(problem -> {
                throw new BadRequestException(problem);
            });
            literal = VALUE_FACTORY.createLiteral(value.value, VALUE_FACTORY.createIRI(datatypeIri));
        } else {
            // no datatype, xsd:string or rdfs:Literal (a class, never a datatype): a plain literal
            literal = VALUE_FACTORY.createLiteral(value.value);
        }

        connection.add(entity, predicate, literal, graph);
    }

    public List<EntitySummaryDto> listEntitySummariesOfTypes(List<String> typeIrisOrCuries, boolean includeSubtypes) {
        return listEntitySummariesOfTypes(typeIrisOrCuries, includeSubtypes, null);
    }

    /**
     * The entity summaries of the given types, sorted by display name. With {@code limit}, at most that many: the
     * reading stops as soon as they are found (the entity editor asks for one more than its drop-down shows, to know
     * whether the list is longer), so that a long list is never read whole.
     */
    public List<EntitySummaryDto> listEntitySummariesOfTypes(List<String> typeIrisOrCuries, boolean includeSubtypes, Integer limit) {
        requireProjectOpen();
        if (typeIrisOrCuries == null || typeIrisOrCuries.isEmpty()) {
            throw new BadRequestException("Type parameter is mandatory.");
        }

        // Union, across every declared range, of (range ∪ its transitive subtypes).
        Set<IRI> typeIrisToList = new LinkedHashSet<>();
        for (String typeIriOrCurie : typeIrisOrCuries) {
            String requestedTypeIri = expandCurieToIri(typeIriOrCurie);
            Set<String> typeIriWithSubtypes = includeSubtypes
                    ? ontologyService.typeIriAndSubtypeIris(requestedTypeIri)
                    : Set.of(requestedTypeIri);
            for (String typeIriText : typeIriWithSubtypes) typeIrisToList.add(VALUE_FACTORY.createIRI(typeIriText));
        }

        // De-dupe by subject: an entity may match more than one candidate type
        // (e.g. two declared ranges whose subtype trees overlap). For each subject, also
        // record which of the candidate types it is actually asserted with (matchedTypes),
        // so callers can group results by the entity's own type rather than the requested range.
        Map<IRI, EntitySummaryDto> entitySummaryByEntity = new LinkedHashMap<>();
        Map<IRI, Set<String>> matchedTypeIrisByEntity = new LinkedHashMap<>();
        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            readingTypes:
            for (IRI typeIri : typeIrisToList) {
                try (var statements = connection.getStatements(null, RDF.TYPE, typeIri)) {
                    while (statements.hasNext()) {
                        Resource subject = statements.next().getSubject();
                        if (!(subject instanceof IRI entity)) continue;
                        if (limit != null && entitySummaryByEntity.size() >= limit && !entitySummaryByEntity.containsKey(entity)) break readingTypes;
                        entitySummaryByEntity.computeIfAbsent(entity, summarizedEntity -> {
                            boolean isInternal = isInternalEntity(connection, summarizedEntity);
                            EntitySummaryDto entitySummary = new EntitySummaryDto();
                            entitySummary.iri = summarizedEntity.stringValue();
                            entitySummary.dataSourceKind = DataSourceKind.fromIsInternal(isInternal);
                            entitySummary.isEditable = isInternal;
                            entitySummary.displayName = displayNameOf(connection, summarizedEntity);
                            entitySummary.createdAt = readCreatedAt(connection, summarizedEntity);
                            entitySummary.modifiedAt = readModifiedAt(connection, summarizedEntity);
                            return entitySummary;
                        });
                        matchedTypeIrisByEntity
                                .computeIfAbsent(entity, absentEntity -> new LinkedHashSet<>())
                                .add(typeIri.stringValue());
                    }
                }
            }
        }

        entitySummaryByEntity.forEach((entity, entitySummary) ->
                entitySummary.matchedTypeIris = new ArrayList<>(matchedTypeIrisByEntity.get(entity)));

        List<EntitySummaryDto> entitySummaries = new ArrayList<>(entitySummaryByEntity.values());
        entitySummaries.sort(Comparator.comparing(summary -> summary.displayName == null ? "" : summary.displayName));
        return entitySummaries;
    }

    /**
     * The summaries of at most {@code limit} entities of the data sources, whatever their type (typed or not), sorted
     * by display name: the candidates of a link value of a text or link property.
     */
    public List<EntitySummaryDto> listEntitySummariesOfAnyType(int limit) {
        requireProjectOpen();
        if (limit < 1) throw new BadRequestException("The limit must be at least 1.");
        String sparql = "SELECT DISTINCT ?s WHERE { GRAPH ?g { ?s ?p ?o } FILTER(isIRI(?s)) "
                + "FILTER(STRSTARTS(STR(?g), \"" + DataSourceService.DATA_SOURCE_GRAPH_IRI_PREFIX + "\")) } LIMIT " + limit;
        List<EntitySummaryDto> entitySummaries = new ArrayList<>();
        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            TupleQuery query = connection.prepareTupleQuery(QueryLanguage.SPARQL, sparql);
            try (TupleQueryResult result = query.evaluate()) {
                while (result.hasNext()) {
                    if (!(result.next().getValue("s") instanceof IRI entity)) continue;
                    boolean isInternal = isInternalEntity(connection, entity);
                    EntitySummaryDto entitySummary = new EntitySummaryDto();
                    entitySummary.iri = entity.stringValue();
                    entitySummary.dataSourceKind = DataSourceKind.fromIsInternal(isInternal);
                    entitySummary.isEditable = isInternal;
                    entitySummary.displayName = displayNameOf(connection, entity);
                    entitySummary.createdAt = readCreatedAt(connection, entity);
                    entitySummary.modifiedAt = readModifiedAt(connection, entity);
                    entitySummary.matchedTypeIris = readTypeIris(connection, entity);
                    entitySummaries.add(entitySummary);
                }
            }
        }
        entitySummaries.sort(Comparator.comparing(summary -> summary.displayName == null ? "" : summary.displayName));
        return entitySummaries;
    }

    public List<EntitySummaryDto> listUntypedEntitySummaries() {

        requireProjectOpen();

        String sparql = """
        SELECT DISTINCT ?s WHERE {
            ?s ?p ?o .
            FILTER(isIRI(?s))
            FILTER NOT EXISTS { ?s a ?anyType }
        }
        """;

        List<EntitySummaryDto> entitySummaries = new ArrayList<>();

        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {

            TupleQuery query = connection.prepareTupleQuery(QueryLanguage.SPARQL, sparql);

            try (TupleQueryResult result = query.evaluate()) {
                while (result.hasNext()) {
                    BindingSet bindingSet = result.next();
                    Value subjectValue = bindingSet.getValue("s");
                    if (!(subjectValue instanceof IRI entity)) continue;

                    boolean isInternal = isInternalEntity(connection, entity);

                    EntitySummaryDto entitySummary = new EntitySummaryDto();
                    entitySummary.iri = entity.stringValue();
                    entitySummary.dataSourceKind = DataSourceKind.fromIsInternal(isInternal);
                    entitySummary.isEditable = isInternal;
                    entitySummary.displayName = displayNameOf(connection, entity);
                    entitySummary.createdAt = readCreatedAt(connection, entity);
                    entitySummary.modifiedAt = readModifiedAt(connection, entity);

                    entitySummaries.add(entitySummary);
                }
            }
        }

        entitySummaries.sort(Comparator.comparing(summary -> summary.displayName == null ? "" : summary.displayName));
        return entitySummaries;
    }


    /**
     * Name of a linked entity, for display: the first literal of {@link #NAME_PREDICATES}, in
     * any graph (the entity may come from an external source), else the name or path of a file or
     * storage location, else for a relation entity the names of the entities it links; "" when it has none, or when the IRI has no statement at
     * all (a dangling link must not prevent opening the entity).
     */
    private String nameOrEmptyOf(RepositoryConnection connection, IRI entity) {
        String name = namePredicateValueOrEmptyOf(connection, entity);
        if (name.isEmpty()) name = fileNameOrPathOrEmptyOf(connection, entity);
        return name.isEmpty() ? relationDisplayNameOf(connection, entity).orElse("") : name;
    }

    /** The first non-blank literal of {@link #NAME_PREDICATES}, in any graph; "" when none. */
    private String namePredicateValueOrEmptyOf(RepositoryConnection connection, IRI entity) {
        for (String labelPredicate : NAME_PREDICATES) {
            try (var statements = connection.getStatements(entity, VALUE_FACTORY.createIRI(labelPredicate), null)) {
                while (statements.hasNext()) {
                    if (statements.next().getObject() instanceof Literal literal && !literal.getLabel().isBlank()) return literal.getLabel();
                }
            }
        }
        return "";
    }

    public EntityDto getEntity(String entityIri) {
        if (entityIri == null || entityIri.isBlank()) {
            throw new BadRequestException("IRI is missing.");
        }
        return getEntity(VALUE_FACTORY.createIRI(entityIri));
    }

    public EntityDto getEntity(IRI entity) {
        requireProjectOpen();
        if (entity == null) {
            throw new BadRequestException("IRI is missing.");
        }

        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            boolean entityHasStatements;
            try (var statements = connection.getStatements(entity, null, null)) {
                entityHasStatements = statements.hasNext();
            }
            if (!entityHasStatements) throw new NotFoundException("Entity not found: " + entity.stringValue());

            EntityDto entityDto = readEntity(connection, entity);
            // the relation entities that link it, each read like an entity (one level deep)
            for (RelationLinks.RelationLink relationLink : RelationLinks.relationsLinking(connection, entity, ontologyService)) {
                entityDto.relations.add(new RelationOfEntityDto(relationLink.sideOfEntity(), relationLink.relationClass().iri(),
                        readEntity(connection, relationLink.relationEntity())));
            }
            return entityDto;
        }
    }

    /** The predicates whose values are given by page: an Instantiation can include thousands of files. */
    private static final Set<IRI> PAGED_PREDICATES = Set.of(PremisTerms.INCLUDES);
    public static final int DEFAULT_VALUE_PAGE_SIZE = 20;
    public static final int MAXIMUM_VALUE_PAGE_SIZE = 500;

    /** One page of the values of a property, in the natural order of the names of the linked entities (the "Show more" of a long list). */
    public EntityPropertyDto getPropertyValuePage(String entityIri, String predicateIri, int offset, int limit) {
        requireProjectOpen();
        if (entityIri == null || entityIri.isBlank() || predicateIri == null || predicateIri.isBlank()) throw new BadRequestException("IRI is missing.");
        if (offset < 0) throw new BadRequestException("The offset cannot be negative.");
        if (limit < 1 || limit > MAXIMUM_VALUE_PAGE_SIZE) throw new BadRequestException("The limit must be between 1 and " + MAXIMUM_VALUE_PAGE_SIZE + ".");
        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            EntityDto entity = readEntity(connection, VALUE_FACTORY.createIRI(entityIri), Integer.MAX_VALUE);
            EntityPropertyDto property = entity.properties.stream().filter(candidateProperty -> candidateProperty.predicateIri.equals(predicateIri)).findFirst()
                    .orElseThrow(() -> new NotFoundException("The entity has no value for " + predicateIri + "."));
            sortValuesByLinkedEntityName(property);
            keepValuePage(property, offset, limit);
            return property;
        }
    }

    private static void sortValuesByLinkedEntityName(EntityPropertyDto property) {
        property.values.sort(Comparator.comparing(value -> value.linkedEntityName == null || value.linkedEntityName.isEmpty()
                ? Objects.requireNonNullElse(value.value, "") : value.linkedEntityName, NaturalOrder.COMPARATOR));
    }

    private static void keepValuePage(EntityPropertyDto property, int offset, int limit) {
        property.valueCount = property.values.size();
        int fromIndex = Math.min(offset, property.values.size());
        property.values = new ArrayList<>(property.values.subList(fromIndex, (int) Math.min((long) fromIndex + limit, property.values.size())));
    }

    private EntityDto readEntity(RepositoryConnection connection, IRI entity) {
        return readEntity(connection, entity, DEFAULT_VALUE_PAGE_SIZE);
    }

    /**
     * One entity, its statements of every graph but the project property graph merged, without its relations; at most
     * {@code maximumPagedValueCount} values of each of the {@link #PAGED_PREDICATES}.
     */
    private EntityDto readEntity(RepositoryConnection connection, IRI entity, int maximumPagedValueCount) {
        boolean isInternal = isInternalEntity(connection, entity);
        IRI internalGraph = internalGraph();
        String internalDataSourceShortName = dataSourceService.internalDataSourceShortName();

        EntityDto entityDto = new EntityDto();
        entityDto.iri = entity.stringValue();
        entityDto.dataSourceKind = DataSourceKind.fromIsInternal(isInternal);
        entityDto.isEditable = isInternal;

        Map<String, EntityPropertyDto> propertyByPredicateIri = new LinkedHashMap<>();
        // cache graph -> shortName resolution within this call, avoid re-querying per triple
        Map<Resource, String> dataSourceShortNameByGraph = new HashMap<>();
        // de-dupe (type, source) pairs in case the same type is asserted in multiple graphs
        Map<String, EntityTypeDto> entityTypeByTypeIriAndKind = new LinkedHashMap<>();

        IRI sameAsGraph = VALUE_FACTORY.createIRI(NamedGraphs.SAME_AS_GRAPH_IRI);
        try (var statements = connection.getStatements(entity, null, null)) {
            while (statements.hasNext()) {
                Statement statement = statements.next();
                if (isInProjectPropertyGraph(statement)) continue;
                IRI predicate = statement.getPredicate();
                Value object = statement.getObject();
                Resource graph = statement.getContext();
                if (sameAsGraph.equals(graph)) {
                    if (object instanceof IRI sameAsEntity) entityDto.sameAs.add(toSameAsDto(connection, sameAsEntity, dataSourceShortNameByGraph));
                    continue;
                }

                boolean isFromInternalGraph = graph != null && graph.equals(internalGraph);
                DataSourceKind dataSourceKind = DataSourceKind.fromIsInternal(isFromInternalGraph);
                String dataSourceShortName = isFromInternalGraph
                        ? internalDataSourceShortName
                        : (graph instanceof IRI ? dataSourceShortNameByGraph.computeIfAbsent(
                        graph, graphOfStatement -> dataSourceService.dataSourceShortNameOfGraph((IRI) graphOfStatement))
                        : null);

                if (predicate.equals(RDF.TYPE)) {
                    if (!object.isIRI()) continue; // ignore malformed type triples

                    String typeIri = object.stringValue();
                    // key by type+source so the same type from two different graphs
                    // of the same "kind" collapses, but internal vs external stays distinct
                    String typeIriAndKindKey = typeIri + "|" + dataSourceKind;

                    entityTypeByTypeIriAndKind.computeIfAbsent(typeIriAndKindKey, absentKey -> {
                        EntityTypeDto entityType = new EntityTypeDto();
                        entityType.iri = typeIri;
                        entityType.dataSourceKind = dataSourceKind;
                        entityType.dataSourceShortName = dataSourceShortName;
                        return entityType;
                    });
                    continue;
                }

                String predicateIri = predicate.stringValue();
                EntityPropertyDto property = propertyByPredicateIri.computeIfAbsent(predicateIri, absentKey -> {
                    EntityPropertyDto newProperty = new EntityPropertyDto();
                    newProperty.predicateIri = predicateIri;
                    newProperty.propertyDefinition = ontologyService.getPropertyDefinition(predicateIri);
                    return newProperty;
                });

                EntityPropertyValueDto value = new EntityPropertyValueDto();
                value.dataSourceKind = dataSourceKind;
                value.dataSourceShortName = dataSourceShortName;

                if (object.isIRI()) {
                    if (property.valueKind == null) property.valueKind = ValueKind.IRI;
                    value.valueKind = ValueKind.IRI;
                    value.value = object.stringValue();
                    value.linkedEntityName = nameOrEmptyOf(connection, (IRI) object);
                } else if (object.isLiteral()) {
                    Literal literal = (Literal) object;
                    if (property.valueKind == null) property.valueKind = ValueKind.LITERAL;
                    value.valueKind = ValueKind.LITERAL;
                    value.value = literal.getLabel();
                    value.datatype = literal.getDatatype() != null ? literal.getDatatype().stringValue() : null;
                    value.languageTag = literal.getLanguage().orElse(null);
                } else {
                    if (property.valueKind == null) property.valueKind = ValueKind.OTHER;
                    value.valueKind = ValueKind.OTHER;
                    value.value = object.stringValue();
                }

                property.values.add(value);
            }
        }

        addRelationWiringAssertedFromLinkedEntities(connection, entity, propertyByPredicateIri, internalGraph, internalDataSourceShortName, dataSourceShortNameByGraph);

        for (IRI pagedPredicate : PAGED_PREDICATES) {
            EntityPropertyDto pagedProperty = propertyByPredicateIri.get(pagedPredicate.stringValue());
            if (pagedProperty == null) continue;
            sortValuesByLinkedEntityName(pagedProperty);
            if (pagedProperty.values.size() > maximumPagedValueCount) keepValuePage(pagedProperty, 0, maximumPagedValueCount);
        }

        entityDto.types.addAll(entityTypeByTypeIriAndKind.values());
        entityDto.properties.addAll(propertyByPredicateIri.values());
        return entityDto;
    }

    /**
     * A relation's source, target or connected entities may be asserted from those entities
     * ({@code <entity> rico:thingIsSourceOfRelation <relation>}) instead of from the relation: they are read as values
     * of the forward property ({@code rico:relationHasSource}…), each with the data source of its statement, so that a
     * relation reads the same whichever way it is wired. Saving the relation writes them back in the forward form.
     */
    private void addRelationWiringAssertedFromLinkedEntities(RepositoryConnection connection, IRI relationEntity,
                                                            Map<String, EntityPropertyDto> propertyByPredicateIri, IRI internalGraph,
                                                            String internalDataSourceShortName, Map<Resource, String> dataSourceShortNameByGraph) {
        IRI sameAsGraph = VALUE_FACTORY.createIRI(NamedGraphs.SAME_AS_GRAPH_IRI);
        RelationLinks.FORWARD_WIRING_PREDICATE_BY_INVERSE.forEach((inversePredicate, forwardPredicate) -> {
            try (var statements = connection.getStatements(null, inversePredicate, relationEntity)) {
                for (Statement statement : statements) {
                    if (!(statement.getSubject() instanceof IRI linkedEntity) || sameAsGraph.equals(statement.getContext())) continue;
                    boolean isFromInternalGraph = internalGraph.equals(statement.getContext());
                    DataSourceKind dataSourceKind = DataSourceKind.fromIsInternal(isFromInternalGraph);
                    EntityPropertyDto forwardProperty = propertyByPredicateIri.computeIfAbsent(forwardPredicate.stringValue(), absentKey -> {
                        EntityPropertyDto newProperty = new EntityPropertyDto();
                        newProperty.predicateIri = forwardPredicate.stringValue();
                        newProperty.valueKind = ValueKind.IRI;
                        newProperty.propertyDefinition = ontologyService.getPropertyDefinition(forwardPredicate.stringValue());
                        return newProperty;
                    });
                    boolean isAlreadyRead = forwardProperty.values.stream().anyMatch(value ->
                            linkedEntity.stringValue().equals(value.value) && value.dataSourceKind == dataSourceKind);
                    if (isAlreadyRead) continue;
                    EntityPropertyValueDto value = new EntityPropertyValueDto();
                    value.valueKind = ValueKind.IRI;
                    value.value = linkedEntity.stringValue();
                    value.linkedEntityName = nameOrEmptyOf(connection, linkedEntity);
                    value.dataSourceKind = dataSourceKind;
                    value.dataSourceShortName = isFromInternalGraph ? internalDataSourceShortName
                            : (statement.getContext() instanceof IRI graph ? dataSourceShortNameByGraph.computeIfAbsent(graph,
                            graphOfStatement -> dataSourceService.dataSourceShortNameOfGraph((IRI) graphOfStatement)) : null);
                    forwardProperty.values.add(value);
                }
            }
        });
    }

    /** One {@code owl:toSameAsDto} target: its name and the data sources holding it. */
    private SameAsDto toSameAsDto(RepositoryConnection connection, IRI sameAsEntity, Map<Resource, String> dataSourceShortNameByGraph) {
        SameAsDto sameAsDto = new SameAsDto();
        sameAsDto.iri = sameAsEntity.stringValue();
        sameAsDto.displayName = displayNameOf(connection, sameAsEntity);
        Set<Resource> graphsOfSameAsEntity = new LinkedHashSet<>();
        try (var statements = connection.getStatements(sameAsEntity, null, null)) {
            while (statements.hasNext()) graphsOfSameAsEntity.add(statements.next().getContext());
        }
        for (Resource graph : graphsOfSameAsEntity) {
            if (!(graph instanceof IRI graphIri) || graphIri.stringValue().equals(NamedGraphs.SAME_AS_GRAPH_IRI)
                    || graphIri.stringValue().equals(NamedGraphs.METADATA_GRAPH_IRI)) continue;
            String dataSourceShortName = dataSourceShortNameByGraph.computeIfAbsent(graph, graphOfStatement -> dataSourceService.dataSourceShortNameOfGraph((IRI) graphOfStatement));
            if (dataSourceShortName != null && !sameAsDto.dataSourceShortNames.contains(dataSourceShortName)) sameAsDto.dataSourceShortNames.add(dataSourceShortName);
        }
        return sameAsDto;
    }    //  UPDATE
    // =========================
    // =========================
    //  UPDATE (Only internal)
    // =========================
    public EntityDto replaceInternalPartOfEntity(String entityIri, ReplaceInternalPartOfEntityRequest request) {

        requireProjectOpen();

        if (entityIri == null || entityIri.isBlank()) {
            throw new BadRequestException("The entity IRI is missing.");
        }
        if (request == null) {
            throw new BadRequestException("Request Body is missing.");
        }

        IRI entity = VALUE_FACTORY.createIRI(entityIri);

        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {

            boolean entityHasStatements;
            try (var statements = connection.getStatements(entity, null, null)) {
                entityHasStatements = statements.hasNext();
            }
            if (!entityHasStatements) {
                throw new NotFoundException("Entity not found : " + entityIri);
            }

            connection.begin();

            IRI internalGraph = internalGraph();
            if (request.properties != null) {
                List<String> typeIrisBeforeUpdate = readTypeIris(connection, entity);

                for (EntityPropertyDto property : request.properties) {

                    if (property == null || property.predicateIri == null || property.predicateIri.isBlank()) {
                        continue;
                    }
                    // the bookkeeping dates are the application's: never replaced nor deleted by the editor
                    if (isBookkeepingPredicate(property.predicateIri)) continue;
                    if (isReadOnlyPredicateOfTypes(property.predicateIri, typeIrisBeforeUpdate)) continue;

                    IRI predicate = VALUE_FACTORY.createIRI(expandCurieToIri(property.predicateIri));
                    connection.remove(entity, predicate, null, internalGraph);
                    removeInternalWiringAssertedFromLinkedEntities(connection, entity, predicate, internalGraph);
                    if (property.values != null && !property.values.isEmpty()) {
                        addPropertyValues(connection, entity, property);
                    }
                }
            }

            if (request.typeIris != null) {
                connection.remove(entity, RDF.TYPE, null, internalGraph);

                for (String typeIri : request.typeIris) {
                    if (typeIri == null) continue;
                    addInternalType(connection, entity, typeIri);
                }
            }

            IRI dctermsModified = VALUE_FACTORY.createIRI("http://purl.org/dc/terms/modified");
            connection.remove(entity, dctermsModified, null, internalGraph);
            Literal modifiedAt = InternalDataBookkeeping.nowLiteral();
            connection.add(entity, dctermsModified, modifiedAt, internalGraph);

            internalDataBookkeeping.refreshInternalDataSourceModifiedDate(connection);

            connection.commit();
        }
        applicationEventPublisher.publishEvent(new ProjectDataChangedEvent(ProjectContext.getOpenProjectName()));

        return getEntity(entity);
    }
    /** A defined folder in use, in any data source: without it, its files would no longer be in any folder. */
    private static void refuseToDeleteFolderInUse(RepositoryConnection connection, IRI definedFolder) {
        List<String> importedDataSourceNames = DataSourceService.namesOfDataSourcesImportedFrom(connection, definedFolder);
        if (!importedDataSourceNames.isEmpty()) {
            throw new ConflictException("This folder cannot be deleted: a data source is imported from it (" + String.join(", ", importedDataSourceNames) + ").");
        }
        try (var statements = connection.getStatements(null, null, definedFolder, false)) {
            for (Statement statement : statements) {
                if (statement.getContext() != null && statement.getContext().stringValue().equals(NamedGraphs.SAME_AS_GRAPH_IRI)) continue;
                throw new ConflictException("Files are stored in this folder: its path and settings are deleted from the files settings page, and its files keep it.");
            }
        }
    }

    //  DELETE (interne uniquement)
// =========================
    public void deleteEntityFromInternalSource(String entityIri) {

        requireProjectOpen();

        if (entityIri == null || entityIri.isBlank()) {
            throw new BadRequestException("The entity IRI is missing.");
        }

        IRI entity = VALUE_FACTORY.createIRI(entityIri);

        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {

            // 1. The entity must exist
            boolean entityHasStatements;
            try (var statements = connection.getStatements(entity, null, null)) {
                entityHasStatements = statements.hasNext();
            }
            if (!entityHasStatements) {
                throw new NotFoundException("Entity not found: " + entityIri);
            }

            // 2. and be editable
            if (!isInternalEntity(connection, entity)) {
                throw new BadRequestException(
                        "The entity cannot be deleted: it comes from an external data source."
                );
            }
            IRI internalGraph = internalGraph();
            boolean isDefinedFolder = DefinedFolderStore.isLocated(connection, entity) || connection.hasStatement(null, PremisTerms.IS_PART_OF, entity, false)
                    && connection.hasStatement(entity, RDF.TYPE, PremisTerms.STORAGE_LOCATION, false);
            if (isDefinedFolder) refuseToDeleteFolderInUse(connection, entity);
            // the Files, storage locations and checksums that may be left without use
            List<IRI> filesAndLocations = FileEntityCleaner.filesAndLocationsOf(connection, entity, internalGraph);
            connection.begin();
            // 3. Its relation entities, which would be left without a source or target
            deleteInternalRelationsLinking(connection, entity, internalGraph);
            // 4. Delete in the internal source ONLY:
            //    every statement whose SUBJECT is the entity, e.g. Jean Dupont → rico:name → "Jean"
            connection.remove(entity, null, null, internalGraph);
            //    and every statement whose object is the entity, e.g. Photo-001 → rico:creator → Jean Dupont
            connection.remove((Resource) null, null, entity, internalGraph);
            //    the Files that only it included, but those that the user has described
            new FileEntityCleaner(new RecordedGraphWriter(connection, internalGraph)).deleteUnused(filesAndLocations);
            if (isDefinedFolder) DefinedFolderStore.deletePathAndSettings(connection, entity);

            // 5. The modification dates
            internalDataBookkeeping.refreshInternalDataSourceModifiedDate(connection);

            connection.commit();
        }
        applicationEventPublisher.publishEvent(new ProjectDataChangedEvent(ProjectContext.getOpenProjectName()));
    }

    /**
     * Replacing the values of a relation's wiring property (rico:relationHasSource…) also replaces those asserted, in
     * the internal graph, from the linked entities with the inverse property (they were read as its values): the
     * application writes the forward form only. The linked entities get their modification date.
     */
    private void removeInternalWiringAssertedFromLinkedEntities(RepositoryConnection connection, IRI relationEntity, IRI forwardPredicate, IRI internalGraph) {
        IRI inversePredicate = RelationLinks.INVERSE_WIRING_PREDICATE_BY_FORWARD.get(forwardPredicate);
        if (inversePredicate == null) return;
        List<Resource> linkedEntities = new ArrayList<>();
        try (var statements = connection.getStatements(null, inversePredicate, relationEntity, internalGraph)) {
            for (Statement statement : statements) linkedEntities.add(statement.getSubject());
        }
        if (linkedEntities.isEmpty()) return;
        connection.remove((Resource) null, inversePredicate, relationEntity, internalGraph);
        IRI dctermsModified = VALUE_FACTORY.createIRI(InternalDataBookkeeping.DCTERMS_MODIFIED);
        Literal modifiedAt = InternalDataBookkeeping.nowLiteral();
        for (Resource linkedEntity : linkedEntities) {
            if (!connection.hasStatement(linkedEntity, null, null, false, internalGraph)) continue;
            connection.remove(linkedEntity, dctermsModified, null, internalGraph);
            connection.add(linkedEntity, dctermsModified, modifiedAt, internalGraph);
        }
    }

    /**
     * Deletes the relation entities that link an entity about to be deleted: a directed relation of which
     * it is the source or the target, a connecting relation left with fewer than two entities without it
     * (else only its link to the entity is removed). A relation with statements in an external source is
     * left as it is: only the internal statements pointing to the entity are removed, as for any entity.
     */
    private void deleteInternalRelationsLinking(RepositoryConnection connection, IRI entity, IRI internalGraph) {
        for (RelationLinks.RelationLink relationLink : RelationLinks.relationsLinking(connection, entity, ontologyService)) {
            IRI relationEntity = relationLink.relationEntity();
            if (RelationLinks.hasStatementOutsideInternalGraph(connection, relationEntity, internalGraph)) continue;
            if (relationLink.relationClass().shape() == RelationShape.CONNECTING) {
                long otherConnectedEntityCount = RelationLinks.connectedEntitiesOf(connection, relationEntity).stream()
                        .filter(connectedEntity -> !connectedEntity.equals(entity)).count();
                if (otherConnectedEntityCount >= 2) {
                    connection.remove(relationEntity, RelationLinks.RELATION_CONNECTS, entity, internalGraph);
                    connection.remove(entity, RelationLinks.THING_IS_CONNECTED_TO_RELATION, relationEntity, internalGraph);
                    continue;
                }
            }
            connection.remove(relationEntity, null, null, internalGraph);
            connection.remove((Resource) null, null, relationEntity, internalGraph);
        }
    }

    // =========================
    //  Helpers for the natural-language agent
    // =========================

    /** Name of an entity, in the {@link #NAME_PREDICATES} order; null if the entity does not exist. */
    public String displayNameOfExistingEntity(IRI entity) {
        requireProjectOpen();
        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            if (!connection.hasStatement(entity, null, null, false)) return null;
            return displayNameOf(connection, entity);
        }
    }

    /**
     * The display names of the IRIs that are entities, i.e. that have a statement as subject in a data source
     * (internal or external): the classes and properties of the ontologies, the graphs and the dangling IRIs are
     * left out of the map. For the SPARQL result table, which makes only those IRIs open the entity editor.
     */
    public Map<String, String> displayNameByEntityIriAmong(Collection<IRI> iris) {
        requireProjectOpen();
        Map<String, String> displayNameByEntityIri = new LinkedHashMap<>();
        if (iris.isEmpty()) return displayNameByEntityIri;
        Resource[] dataSourceGraphs = dataSourceService.dataSourceShortNameByGraph().keySet().toArray(new Resource[0]);
        if (dataSourceGraphs.length == 0) return displayNameByEntityIri;
        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            for (IRI iri : iris) {
                if (!connection.hasStatement(iri, null, null, false, dataSourceGraphs)) continue;
                displayNameByEntityIri.put(iri.stringValue(), displayNameOf(connection, iri));
            }
        }
        return displayNameByEntityIri;
    }

    public boolean entityExists(IRI entity) {
        requireProjectOpen();
        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            return connection.hasStatement(entity, null, null, false);
        }
    }

    public List<String> typeIrisOf(IRI entity) {
        requireProjectOpen();
        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            return readTypeIris(connection, entity);
        }
    }

    /**
     * Entities whose name (any of {@link #NAME_PREDICATES}) matches {@code text}, best first.
     * Case- and accent-insensitive, and tolerant of small spelling differences
     * ("dupond" finds "Dupont"). Only data graphs are searched: not the RiC-O ontology graph,
     * not the metadata graphs.
     *
     * @param typeIri optional; when set, only entities of that type or one of its subtypes
     */
    public List<CandidateEntityDto> searchEntitiesByName(String searchText, String typeIriOrCurie, int limit) {
        return searchEntitiesByNameAmongTypes(searchText, typeIriOrCurie == null || typeIriOrCurie.isBlank() ? List.of() : List.of(typeIriOrCurie), limit);
    }

    /** {@link #searchEntitiesByName(String, String, int)} for several types: entities of one of them or of a subtype. */
    public List<CandidateEntityDto> searchEntitiesByNameAmongTypes(String searchText, List<String> typeIrisOrCuries, int limit) {
        requireProjectOpen();
        Set<String> searchWords = new LinkedHashSet<>(TextNormalizer.foldedTokens(searchText));
        if (searchWords.isEmpty()) return List.of();
        String foldedSearchText = String.join(" ", searchWords);

        StringBuilder namePredicatesValuesClause = new StringBuilder();
        for (String namePredicate : NAME_PREDICATES) namePredicatesValuesClause.append('<').append(namePredicate).append("> ");
        String typeFilter = "";
        Set<String> typeIrisWithSubtypes = new LinkedHashSet<>();
        for (String typeIriOrCurie : typeIrisOrCuries == null ? List.<String>of() : typeIrisOrCuries) {
            if (typeIriOrCurie != null && !typeIriOrCurie.isBlank()) typeIrisWithSubtypes.addAll(ontologyService.typeIriAndSubtypeIris(expandCurieToIri(typeIriOrCurie)));
        }
        if (!typeIrisWithSubtypes.isEmpty()) {
            StringBuilder typeIrisValuesClause = new StringBuilder();
            for (String typeIri : typeIrisWithSubtypes) typeIrisValuesClause.append('<').append(typeIri).append("> ");
            typeFilter = "?s a ?t . VALUES ?t { " + typeIrisValuesClause + "}";
        }
        String sparql = "SELECT ?s ?label WHERE { VALUES ?p { " + namePredicatesValuesClause + "} "
                + "GRAPH ?g { ?s ?p ?label } FILTER(isLiteral(?label) && isIRI(?s)) "
                + "FILTER(?g != <" + NamedGraphs.METADATA_GRAPH_IRI + "> && ?g != <" + NamedGraphs.RICO_ONTOLOGY_GRAPH_IRI + ">) "
                + "FILTER(!STRSTARTS(STR(?g), \"" + RdfNamespaces.APP_NAMESPACE + "/projects#\")) "
                + typeFilter + " } LIMIT 50000";

        Map<IRI, Double> bestNameMatchScoreByEntity = new LinkedHashMap<>();
        Map<IRI, String> bestMatchingNameByEntity = new HashMap<>();
        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            TupleQuery query = connection.prepareTupleQuery(QueryLanguage.SPARQL, sparql);
            query.setMaxExecutionTime(10);
            try (TupleQueryResult queryResult = query.evaluate()) {
                while (queryResult.hasNext()) {
                    BindingSet bindingSet = queryResult.next();
                    IRI entity = (IRI) bindingSet.getValue("s");
                    String name = bindingSet.getValue("label").stringValue();
                    double nameMatchScore = nameMatchScore(foldedSearchText, searchWords, name);
                    if (nameMatchScore < 0.75) continue;
                    if (nameMatchScore > bestNameMatchScoreByEntity.getOrDefault(entity, 0.0)) {
                        bestNameMatchScoreByEntity.put(entity, nameMatchScore);
                        bestMatchingNameByEntity.put(entity, name);
                    }
                }
            }

            List<IRI> entitiesBestFirst = new ArrayList<>(bestNameMatchScoreByEntity.keySet());
            entitiesBestFirst.sort((entityA, entityB) -> Double.compare(bestNameMatchScoreByEntity.get(entityB), bestNameMatchScoreByEntity.get(entityA)));
            List<CandidateEntityDto> candidateEntities = new ArrayList<>();
            IRI internalGraph = internalGraph();
            for (IRI entity : entitiesBestFirst.subList(0, Math.min(limit, entitiesBestFirst.size()))) {
                CandidateEntityDto candidateEntity = new CandidateEntityDto();
                candidateEntity.iri = entity.stringValue();
                candidateEntity.displayName = bestMatchingNameByEntity.get(entity);
                candidateEntity.typeIris = readTypeIris(connection, entity);
                boolean isInternal = connection.hasStatement(entity, null, null, false, internalGraph);
                candidateEntity.dataSourceKind = DataSourceKind.fromIsInternal(isInternal);
                if (!isInternal) {
                    try (var statements = connection.getStatements(entity, null, null)) {
                        while (statements.hasNext() && candidateEntity.dataSourceShortName == null) {
                            Resource graph = statements.next().getContext();
                            if (graph instanceof IRI graphIri && !graphIri.stringValue().equals(NamedGraphs.METADATA_GRAPH_IRI)) {
                                candidateEntity.dataSourceShortName = dataSourceService.dataSourceShortNameOfGraph(graphIri);
                            }
                        }
                    }
                }
                candidateEntity.nameMatchScore = Math.round(bestNameMatchScoreByEntity.get(entity) * 100) / 100.0;
                candidateEntities.add(candidateEntity);
            }
            return candidateEntities;
        }
    }

    /** Label, types and source of one existing entity, read from the store; null if it does not exist. */
    public CandidateEntityDto candidateEntityOf(IRI entity) {
        requireProjectOpen();
        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            if (!connection.hasStatement(entity, null, null, false)) return null;
            CandidateEntityDto candidateEntity = new CandidateEntityDto();
            candidateEntity.iri = entity.stringValue();
            candidateEntity.displayName = displayNameOf(connection, entity);
            candidateEntity.typeIris = readTypeIris(connection, entity);
            boolean isInternal = connection.hasStatement(entity, null, null, false, internalGraph());
            candidateEntity.dataSourceKind = DataSourceKind.fromIsInternal(isInternal);
            if (!isInternal) {
                try (var statements = connection.getStatements(entity, null, null)) {
                    while (statements.hasNext() && candidateEntity.dataSourceShortName == null) {
                        Resource graph = statements.next().getContext();
                        if (graph instanceof IRI graphIri && !graphIri.stringValue().equals(NamedGraphs.METADATA_GRAPH_IRI)) {
                            candidateEntity.dataSourceShortName = dataSourceService.dataSourceShortNameOfGraph(graphIri);
                        }
                    }
                }
            }
            candidateEntity.nameMatchScore = 1.0;
            return candidateEntity;
        }
    }

    /** 1 for the same words, 0.9 when every query word appears, else a discounted mean best-word similarity. */
    public static double nameMatchScore(String foldedSearchText, Set<String> searchWords, String name) {
        List<String> nameWords = TextNormalizer.foldedTokens(name);
        if (nameWords.isEmpty()) return 0;
        if (String.join(" ", nameWords).equals(foldedSearchText)) return 1.0;
        if (nameWords.containsAll(searchWords)) return 0.9;
        double similaritySum = 0;
        for (String searchWord : searchWords) {
            double bestWordSimilarity = 0;
            for (String nameWord : nameWords) bestWordSimilarity = Math.max(bestWordSimilarity, TextNormalizer.levenshteinSimilarity(searchWord, nameWord));
            similaritySum += bestWordSimilarity;
        }
        return (similaritySum / searchWords.size()) * 0.85;
    }

}