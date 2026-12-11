package fr.cnrs.lacito.fieldarchive.services;

import fr.cnrs.lacito.fieldarchive.dtos.ValueKind;

import fr.cnrs.lacito.fieldarchive.dtos.DataSourceKind;

import fr.cnrs.lacito.fieldarchive.core.ProjectContext;
import fr.cnrs.lacito.fieldarchive.core.NamedGraphs;
import fr.cnrs.lacito.fieldarchive.core.RdfNamespaces;
import fr.cnrs.lacito.fieldarchive.dtos.*;
import fr.cnrs.lacito.fieldarchive.dtos.*;
import fr.cnrs.lacito.fieldarchive.exception.BadRequestException;
import fr.cnrs.lacito.fieldarchive.exception.NotFoundException;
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

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.*;

@Service
public class RdfEntityService {

    private static final ValueFactory VALUE_FACTORY = SimpleValueFactory.getInstance();

    private final ProjectService projectService;
    private final DataSourceService dataSourceService;
    private final OntologyService ontologyService;
    private final InternalDataBookkeeping bookkeeping;
    private final ApplicationEventPublisher applicationEventPublisher;

    /**
     * Properties read, in this order, to name an entity. The single source of truth for
     * {@link #bestLabel}, the label search and the natural-language agent's prompt.
     */
    public static final List<String> LABEL_PREDICATES = List.of(
            RdfNamespaces.RICO_NAMESPACE + "name",
            "http://www.w3.org/2000/01/rdf-schema#label",
            "http://purl.org/dc/terms/title",
            "http://xmlns.com/foaf/0.1/name"
    );

    public RdfEntityService(ProjectService projectService, DataSourceService dataSourceService, OntologyService ontologyService,
                            InternalDataBookkeeping bookkeeping, ApplicationEventPublisher applicationEventPublisher) {
        this.projectService = projectService;
        this.dataSourceService = dataSourceService;
        this.ontologyService = ontologyService;
        this.bookkeeping = bookkeeping;
        this.applicationEventPublisher = applicationEventPublisher;
    }
    private IRI internalCtx() {
        return dataSourceService.internalDataSourceGraphIri();
    }

    private static final Map<String, String> PREFIX = Map.of(
            "app", RdfNamespaces.APP_NAMESPACE,
            "ric", RdfNamespaces.RICO_NAMESPACE,
            "rdf", "http://www.w3.org/1999/02/22-rdf-syntax-ns#",
            "rdfs", "http://www.w3.org/2000/01/rdf-schema#",
            "xsd", "http://www.w3.org/2001/XMLSchema#",
            "dcterms", "http://purl.org/dc/terms/",
            "foaf", "http://xmlns.com/foaf/0.1/"
    );

    private IRI iriFromKey(String entityIri, String key) {
        String typeIri = expand(entityIri);
        String entityTypeName = typeIri.substring(Math.max(typeIri.lastIndexOf('#'), typeIri.lastIndexOf('/')) + 1);
        ProjectDto currentProject = this.projectService.getOpenProject();
        return VALUE_FACTORY.createIRI(currentProject.iriPrefix + '/' + entityTypeName +'/' + key);
    }

    /** A new entity IRI, {@code <project prefix>/<typeLocalName>/<uuid>}, the scheme used for every created entity. */
    public IRI mintIri(String typeIri) {
        requireProjectOpen();
        return iriFromKey(typeIri, UUID.randomUUID().toString());
    }

    private void requireProjectOpen() {
        if (!ProjectContext.isProjectOpen()) throw new BadRequestException("Aucun projet ouvert.");
    }

    private String expand(String iriOrCurie) {
        if (iriOrCurie == null || iriOrCurie.isBlank()) {
            throw new BadRequestException("IRI/CURIE vide.");
        }
        String s = iriOrCurie.trim();
        if (s.startsWith("http://") || s.startsWith("https://") || s.startsWith("urn:")) return s;

        int idx = s.indexOf(':');
        if (idx <= 0) throw new BadRequestException("CURIE invalide: " + s);

        String p = s.substring(0, idx);
        String local = s.substring(idx + 1);
        String ns = PREFIX.get(p);
        if (ns == null) throw new BadRequestException("Prefix inconnu: " + p);

        return ns + local;
    }

    private boolean isInternalEntity(RepositoryConnection connection, IRI subject) {
        // Si l'entité a au moins un triplet dans le graphe interne, on la considère interne/éditable
        IRI CTX_INTERNAL = internalCtx();

        try (var statements = connection.getStatements(subject, null, null, CTX_INTERNAL)) {
            return statements.hasNext();
        }
    }

    private List<String> readTypes(RepositoryConnection connection, IRI subject) {
        List<String> out = new ArrayList<>();
        try (var statements = connection.getStatements(subject, RDF.TYPE, null)) {
            while (statements.hasNext()) {
                Value o = statements.next().getObject();
                if (o.isIRI()) out.add(o.stringValue());
            }
        }
        return out;
    }

    private String bestLabel(RepositoryConnection connection, IRI subject) {

        // 0-3) rico:name (TOP PRIORITY), rdfs:label, dcterms:title, foaf:name
        for (String labelPredicate : LABEL_PREDICATES) {
            try (var st = connection.getStatements(subject, VALUE_FACTORY.createIRI(labelPredicate), null)) {
                if (st.hasNext()) return st.next().getObject().stringValue();
            }
        }

        // 4) fallback: ANY literal except dates
        try (var st = connection.getStatements(subject, null, null)) {
            while (st.hasNext()) {
                Value o = st.next().getObject();
                if (o.isLiteral() && !(o instanceof Literal l && l.getDatatype().equals(XSD.DATETIME))) {
                    return o.stringValue();
                }
            }
        }

        // 5) final fallback
        return subject.stringValue();
    }

    private String getModificationDate(RepositoryConnection connection, IRI subject) {
        IRI modified = VALUE_FACTORY.createIRI("http://purl.org/dc/terms/modified");

        try (var st = connection.getStatements(subject, modified, null)) {
            if (st.hasNext()) {
                Value o = st.next().getObject();
                if (o.isLiteral()) {
                    return o.stringValue();
                }
            }
        }
        return null;
    }

    private String getCreationDate(RepositoryConnection connection, IRI subject) {
        IRI created = VALUE_FACTORY.createIRI("http://purl.org/dc/terms/created");

        try (var st = connection.getStatements(subject, created, null)) {
            if (st.hasNext()) {
                Value o = st.next().getObject();
                if (o.isLiteral()) {
                    return o.stringValue();
                }
            }
        }
        return null;
    }

    // =========================
    //  CREATE
    // =========================
    public EntityDto create(CreateEntityRequest request) {
        requireProjectOpen();
        if (request == null) throw new BadRequestException("Body is missing.");
        if (request.types == null || request.types.isEmpty()) {
            throw new BadRequestException("Entity type is mandatory (at least one)");
        }
        for (EntityTypeDto t : request.types) {
            if (t == null || t.iri == null || t.iri.isBlank()) {
                throw new BadRequestException("Each entity type must have a non-empty iri");
            }
        }

        String entityKey = UUID.randomUUID().toString();
        IRI subject = iriFromKey(request.types.get(0).iri, entityKey);

        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            connection.begin();
            IRI CTX_INTERNAL = internalCtx();

            // rdf:type
            for (EntityTypeDto t : request.types) {
                IRI typeIri = VALUE_FACTORY.createIRI(expand(t.iri));
                connection.add(subject, RDF.TYPE, typeIri, CTX_INTERNAL);
            }

            IRI createdPredicate = VALUE_FACTORY.createIRI("http://purl.org/dc/terms/created");
            Literal createdLiteral = VALUE_FACTORY.createLiteral(Instant.now().toString(), XSD.DATETIME);
            connection.add(subject, createdPredicate, createdLiteral, CTX_INTERNAL);

            // properties
            if (request.properties != null) {
                for (EntityPropertyDto p : request.properties) {
                    addProperty(connection, subject, p);
                }
            }
            bookkeeping.touchInternalDataSource(connection);
            connection.commit();
        }
        applicationEventPublisher.publishEvent(new ProjectDataChangedEvent(ProjectContext.getOpenProjectName()));

        return getByIri(subject);
    }

    private void addType(RepositoryConnection connection, IRI subject, String type){
        if (type == null) return ;
        IRI CTX_INTERNAL = internalCtx();
        IRI typeIri = VALUE_FACTORY.createIRI(expand(type));
        connection.add(subject, RDF.TYPE, typeIri, CTX_INTERNAL);
    }

    private void addProperty(RepositoryConnection connection, IRI subject, EntityPropertyDto p) {
        if (p == null) return;
        if (p.predicateIri == null || p.predicateIri.isBlank()) {
            throw new BadRequestException("Predicate is mandatory!");
        }
        if (p.valueKind == null) {
            throw new BadRequestException("Predicate's value kind is mandatory (LITERAL|IRI).");
        }
        if (p.values == null || p.values.isEmpty()) {
            throw new BadRequestException("At least one value is mandatory for predicate: " + p.predicateIri);
        }

        IRI CTX_INTERNAL = internalCtx();
        IRI pred = VALUE_FACTORY.createIRI(expand(p.predicateIri));

        for (EntityPropertyValueDto v : p.values) {
            addValue(connection, subject, pred, CTX_INTERNAL, p.valueKind, v);
        }
    }

    private void addValue(RepositoryConnection connection, IRI subject, IRI pred, IRI ctx, ValueKind valueKind, EntityPropertyValueDto v) {
        if (v == null) return;

        if (valueKind == ValueKind.IRI) {
            if (v.value == null || v.value.isBlank()) throw new BadRequestException("value obligatoire pour valueKind=IRI.");
            IRI obj = VALUE_FACTORY.createIRI(expand(v.value));
            connection.add(subject, pred, obj, ctx);
            return;
        }

        if (valueKind != ValueKind.LITERAL) {
            throw new BadRequestException("valueKind invalide: " + valueKind);
        }

        if (v.value == null) throw new BadRequestException("value obligatoire pour valueKind=LITERAL.");

        Literal lit;
        if (v.languageTag != null && !v.languageTag.isBlank()) {
            lit = VALUE_FACTORY.createLiteral(v.value, v.languageTag.trim());
        } else if (v.datatype != null && !v.datatype.isBlank()) {
            IRI dt = VALUE_FACTORY.createIRI(expand(v.datatype));
            lit = VALUE_FACTORY.createLiteral(v.value, dt);
        } else {
            lit = VALUE_FACTORY.createLiteral(v.value);
        }

        connection.add(subject, pred, lit, ctx);
    }

    public List<EntitySummaryDto> listByTypes(List<String> typeCuriesOrIris, boolean includeSubtypes) {
        requireProjectOpen();
        if (typeCuriesOrIris == null || typeCuriesOrIris.isEmpty()) {
            throw new BadRequestException("Type parameter is mandatory.");
        }

        // Union, across every declared range, of (range ∪ its transitive subtypes).
        Set<IRI> candidateTypes = new LinkedHashSet<>();
        for (String typeCurieOrIri : typeCuriesOrIris) {
            String seedIri = expand(typeCurieOrIri);
            Set<String> seeds = includeSubtypes
                    ? ontologyService.expandWithSubtypes(seedIri)
                    : Set.of(seedIri);
            for (String s : seeds) candidateTypes.add(VALUE_FACTORY.createIRI(s));
        }

        // De-dupe by subject: an entity may match more than one candidate type
        // (e.g. two declared ranges whose subtype trees overlap). For each subject, also
        // record which of the candidate types it is actually asserted with (matchedTypes),
        // so callers can group results by the entity's own type rather than the requested range.
        Map<IRI, EntitySummaryDto> bySubject = new LinkedHashMap<>();
        Map<IRI, Set<String>> matchedTypesBySubject = new LinkedHashMap<>();
        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            for (IRI typeIri : candidateTypes) {
                try (var statements = connection.getStatements(null, RDF.TYPE, typeIri)) {
                    while (statements.hasNext()) {
                        Resource s = statements.next().getSubject();
                        if (!(s instanceof IRI subject)) continue;
                        bySubject.computeIfAbsent(subject, subj -> {
                            boolean internal = isInternalEntity(connection, subj);
                            EntitySummaryDto dto = new EntitySummaryDto();
                            dto.iri = subj.stringValue();
                            dto.dataSourceKind = DataSourceKind.of(internal);
                            dto.isEditable = internal;
                            dto.label = bestLabel(connection, subj);
                            dto.createdAt = getCreationDate(connection, subj);
                            dto.modifiedAt = getModificationDate(connection, subj);
                            return dto;
                        });
                        matchedTypesBySubject
                                .computeIfAbsent(subject, k -> new LinkedHashSet<>())
                                .add(typeIri.stringValue());
                    }
                }
            }
        }

        bySubject.forEach((subject, dto) ->
                dto.matchedTypeIris = new ArrayList<>(matchedTypesBySubject.get(subject)));

        List<EntitySummaryDto> out = new ArrayList<>(bySubject.values());
        out.sort(Comparator.comparing(a -> a.label == null ? "" : a.label));
        return out;
    }

    public List<EntitySummaryDto> listWithoutType() {

        requireProjectOpen();

        String sparql = """
        SELECT DISTINCT ?s WHERE {
            ?s ?p ?o .
            FILTER(isIRI(?s))
            FILTER NOT EXISTS { ?s a ?anyType }
        }
        """;

        List<EntitySummaryDto> out = new ArrayList<>();

        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {

            TupleQuery query = connection.prepareTupleQuery(QueryLanguage.SPARQL, sparql);

            try (TupleQueryResult result = query.evaluate()) {
                while (result.hasNext()) {
                    BindingSet bs = result.next();
                    Value v = bs.getValue("s");
                    if (!(v instanceof IRI subject)) continue;

                    boolean internal = isInternalEntity(connection, subject);

                    EntitySummaryDto dto = new EntitySummaryDto();
                    dto.iri = subject.stringValue();
                    dto.dataSourceKind = DataSourceKind.of(internal);
                    dto.isEditable = internal;
                    dto.label = bestLabel(connection, subject);
                    dto.createdAt = getCreationDate(connection, subject);
                    dto.modifiedAt = getModificationDate(connection, subject);

                    out.add(dto);
                }
            }
        }

        out.sort(Comparator.comparing(a -> a.label == null ? "" : a.label));
        return out;
    }


    /**
     * Name of a linked entity, for display: the first literal of {@link #LABEL_PREDICATES}, in
     * any graph (the entity may come from an external source); "" when it has none, or when the
     * IRI has no statement at all (a dangling link must not prevent opening the entity).
     */
    private String linkedEntityName(RepositoryConnection connection, IRI subject) {
        for (String labelPredicate : LABEL_PREDICATES) {
            try (var st = connection.getStatements(subject, VALUE_FACTORY.createIRI(labelPredicate), null)) {
                while (st.hasNext()) {
                    if (st.next().getObject() instanceof Literal lit && !lit.getLabel().isBlank()) return lit.getLabel();
                }
            }
        }
        return "";
    }

    public EntityDto getByIri(String entityIri) {
        if (entityIri == null || entityIri.isBlank()) {
            throw new BadRequestException("IRI is missing.");
        }
        return getByIri(VALUE_FACTORY.createIRI(entityIri));
    }

    public EntityDto getByIri(IRI subject) {
        requireProjectOpen();
        if (subject == null) {
            throw new BadRequestException("IRI is missing.");
        }

        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            boolean exists;
            try (var st = connection.getStatements(subject, null, null)) {
                exists = st.hasNext();
            }
            if (!exists) throw new NotFoundException("Entity not found: " + subject.stringValue());

            boolean internal = isInternalEntity(connection, subject);
            IRI CTX_INTERNAL = internalCtx();

            EntityDto dto = new EntityDto();
            dto.iri = subject.stringValue();
            dto.dataSourceKind = DataSourceKind.of(internal);
            dto.isEditable = internal;

            Map<String, EntityPropertyDto> byPredicate = new LinkedHashMap<>();
            // cache graph -> shortName resolution within this call, avoid re-querying per triple
            Map<Resource, String> shortNameCache = new HashMap<>();
            // de-dupe (type, source) pairs in case the same type is asserted in multiple graphs
            Map<String, EntityTypeDto> typesByKey = new LinkedHashMap<>();

            IRI ctxMatching = VALUE_FACTORY.createIRI(NamedGraphs.SAME_AS_GRAPH_IRI);
            try (var statements = connection.getStatements(subject, null, null)) {
                while (statements.hasNext()) {
                    Statement st = statements.next();
                    IRI pred = st.getPredicate();
                    Value obj = st.getObject();
                    Resource ctx = st.getContext();
                    if (ctxMatching.equals(ctx)) {
                        if (obj instanceof IRI other) dto.sameAs.add(sameAs(connection, other, shortNameCache));
                        continue;
                    }

                    boolean fromInternal = ctx != null && ctx.equals(CTX_INTERNAL);
                    DataSourceKind source = DataSourceKind.of(fromInternal);
                    String shortName = fromInternal
                            ? "internal"
                            : (ctx instanceof IRI ? shortNameCache.computeIfAbsent(
                            ctx, c -> dataSourceService.dataSourceShortNameOfGraph((IRI) c))
                            : null);

                    if (pred.equals(RDF.TYPE)) {
                        if (!obj.isIRI()) continue; // ignore malformed type triples

                        String typeIri = obj.stringValue();
                        // key by type+source so the same type from two different graphs
                        // of the same "kind" collapses, but internal vs external stays distinct
                        String key = typeIri + "|" + source;

                        typesByKey.computeIfAbsent(key, k -> {
                            EntityTypeDto t = new EntityTypeDto();
                            t.iri = typeIri;
                            t.dataSourceKind = source;
                            t.dataSourceShortName = shortName;
                            return t;
                        });
                        continue;
                    }

                    String predKey = pred.stringValue();
                    EntityPropertyDto p = byPredicate.computeIfAbsent(predKey, k -> {
                        EntityPropertyDto newP = new EntityPropertyDto();
                        newP.predicateIri = predKey;
                        newP.propertyDefinition = ontologyService.getPropertyDefinitionByIri(predKey);
                        return newP;
                    });

                    EntityPropertyValueDto v = new EntityPropertyValueDto();
                    v.dataSourceKind = source;
                    v.dataSourceShortName = shortName;

                    if (obj.isIRI()) {
                        if (p.valueKind == null) p.valueKind = ValueKind.IRI;
                        v.value = obj.stringValue();
                        v.linkedEntityName = linkedEntityName(connection, (IRI) obj);
                    } else if (obj.isLiteral()) {
                        Literal lit = (Literal) obj;
                        if (p.valueKind == null) p.valueKind = ValueKind.LITERAL;
                        v.value = lit.getLabel();
                        v.datatype = lit.getDatatype() != null ? lit.getDatatype().stringValue() : null;
                        v.languageTag = lit.getLanguage().orElse(null);
                    } else {
                        if (p.valueKind == null) p.valueKind = ValueKind.OTHER;
                        v.value = obj.stringValue();
                    }

                    p.values.add(v);
                }
            }

            dto.types.addAll(typesByKey.values());
            dto.properties.addAll(byPredicate.values());
            return dto;
        }
    }

    /** One {@code owl:sameAs} target: its name and the data sources holding it. */
    private SameAsDto sameAs(RepositoryConnection connection, IRI other, Map<Resource, String> shortNameCache) {
        SameAsDto s = new SameAsDto();
        s.iri = other.stringValue();
        s.label = bestLabel(connection, other);
        Set<Resource> graphs = new LinkedHashSet<>();
        try (var st = connection.getStatements(other, null, null)) {
            while (st.hasNext()) graphs.add(st.next().getContext());
        }
        for (Resource g : graphs) {
            if (!(g instanceof IRI gi) || gi.stringValue().equals(NamedGraphs.SAME_AS_GRAPH_IRI)
                    || gi.stringValue().equals(NamedGraphs.METADATA_GRAPH_IRI)) continue;
            String name = shortNameCache.computeIfAbsent(g, c -> dataSourceService.dataSourceShortNameOfGraph((IRI) c));
            if (name != null && !s.dataSourceShortNames.contains(name)) s.dataSourceShortNames.add(name);
        }
        return s;
    }    //  UPDATE
    // =========================
    // =========================
    //  UPDATE (Only internal)
    // =========================
    public EntityDto replaceInternalPart(String entityIri, ReplaceInternalPartOfEntityRequest request) {

        requireProjectOpen();

        if (entityIri == null || entityIri.isBlank()) {
            throw new BadRequestException("The entity IRI is missing.");
        }
        if (request == null) {
            throw new BadRequestException("Request Body is missing.");
        }

        IRI subject = VALUE_FACTORY.createIRI(entityIri);

        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {

            boolean exists;
            try (var st = connection.getStatements(subject, null, null)) {
                exists = st.hasNext();
            }
            if (!exists) {
                throw new NotFoundException("Entity not found : " + entityIri);
            }

            connection.begin();

            IRI CTX_INTERNAL = internalCtx();
            if (request.properties != null) {

                for (EntityPropertyDto p : request.properties) {

                    if (p == null || p.predicateIri == null || p.predicateIri.isBlank()) {
                        continue;
                    }

                    IRI pred = VALUE_FACTORY.createIRI(expand(p.predicateIri));
                    connection.remove(subject, pred, null, CTX_INTERNAL);

                    if(p.values.isEmpty()){
                        connection.remove(subject, pred, null, CTX_INTERNAL);
                    }

                    if (p.values != null && !p.values.isEmpty()) {
                        addProperty(connection, subject, p);
                    }
                }
            }

            if (request.typeIris != null) {
                connection.remove(subject, RDF.TYPE, null, CTX_INTERNAL);

                for (String type : request.typeIris) {
                    if (type == null) continue;
                    addType(connection, subject, type);
                }
            }

            IRI modifiedPredicate = VALUE_FACTORY.createIRI("http://purl.org/dc/terms/modified");
            connection.remove(subject, modifiedPredicate, null, CTX_INTERNAL);
            Literal modifiedLiteral = VALUE_FACTORY.createLiteral(Instant.now().toString(), XSD.DATETIME);
            connection.add(subject, modifiedPredicate, modifiedLiteral, CTX_INTERNAL);

            bookkeeping.touchInternalDataSource(connection);

            connection.commit();
        }
        applicationEventPublisher.publishEvent(new ProjectDataChangedEvent(ProjectContext.getOpenProjectName()));

        return getByIri(subject);
    }
    //  DELETE (interne uniquement)
// =========================
    public void deleteFromInternalSource(String entityIri) {

        requireProjectOpen();

        if (entityIri == null || entityIri.isBlank()) {
            throw new BadRequestException("The entity IRI is missing.");
        }

        IRI subject = VALUE_FACTORY.createIRI(entityIri);

        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {

            // 1 Vérifier existence
            boolean exists;
            try (var st = connection.getStatements(subject, null, null)) {
                exists = st.hasNext();
            }
            if (!exists) {
                throw new NotFoundException("Entity not found: " + entityIri);
            }

            // 2 Vérifier éditable
            if (!isInternalEntity(connection, subject)) {
                throw new BadRequestException(
                        "Deletion of entity is not allowed : Entity is from an external DataSource"
                );
            }
            IRI CTX_INTERNAL = internalCtx();
            connection.begin();
            // 3 Supprimer UNIQUEMENT dans la source interne
            //Supprimer tous les triplets où l'entité est SUJET
            //    ex: Jean Dupont → rico:name → "Jean"
            connection.remove(subject, null, null, CTX_INTERNAL);
            //Supprimer tous les trilplets où l'entité est objet
            //    ex: Photo-001 → rico:creator → Jean Dupont  ← on supprime ça aussi
            connection.remove((Resource) null, null, subject, CTX_INTERNAL);

            // 4 Mettre à jour lastSync
            bookkeeping.touchInternalDataSource(connection);

            connection.commit();
        }
        applicationEventPublisher.publishEvent(new ProjectDataChangedEvent(ProjectContext.getOpenProjectName()));
    }

    // =========================
    //  Helpers for the natural-language agent
    // =========================

    /** Name of an entity, in the {@link #LABEL_PREDICATES} order; null if the entity does not exist. */
    public String bestLabel(IRI subject) {
        requireProjectOpen();
        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            if (!connection.hasStatement(subject, null, null, false)) return null;
            return bestLabel(connection, subject);
        }
    }

    public boolean exists(IRI subject) {
        requireProjectOpen();
        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            return connection.hasStatement(subject, null, null, false);
        }
    }

    public List<String> typesOf(IRI subject) {
        requireProjectOpen();
        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            return readTypes(connection, subject);
        }
    }

    /**
     * Entities whose name (any of {@link #LABEL_PREDICATES}) matches {@code text}, best first.
     * Case- and accent-insensitive, and tolerant of small spelling differences
     * ("dupond" finds "Dupont"). Only data graphs are searched: not the RiC-O ontology graph,
     * not the metadata graphs.
     *
     * @param typeIri optional; when set, only entities of that type or one of its subtypes
     */
    public List<CandidateEntityDto> searchByLabel(String text, String typeIri, int limit) {
        requireProjectOpen();
        Set<String> queryWords = new LinkedHashSet<>(TextNormalizer.foldedTokens(text));
        if (queryWords.isEmpty()) return List.of();
        String foldedQuery = String.join(" ", queryWords);

        StringBuilder values = new StringBuilder();
        for (String p : LABEL_PREDICATES) values.append('<').append(p).append("> ");
        String typeFilter = "";
        if (typeIri != null && !typeIri.isBlank()) {
            StringBuilder types = new StringBuilder();
            for (String t : ontologyService.expandWithSubtypes(expand(typeIri))) types.append('<').append(t).append("> ");
            typeFilter = "?s a ?t . VALUES ?t { " + types + "}";
        }
        String sparql = "SELECT ?s ?label WHERE { VALUES ?p { " + values + "} "
                + "GRAPH ?g { ?s ?p ?label } FILTER(isLiteral(?label) && isIRI(?s)) "
                + "FILTER(?g != <" + NamedGraphs.METADATA_GRAPH_IRI + "> && ?g != <" + NamedGraphs.RICO_ONTOLOGY_GRAPH_IRI + ">) "
                + "FILTER(!STRSTARTS(STR(?g), \"" + RdfNamespaces.APP_NAMESPACE + "/projects#\")) "
                + typeFilter + " } LIMIT 50000";

        Map<IRI, Double> bestScore = new LinkedHashMap<>();
        Map<IRI, String> bestLabelOf = new HashMap<>();
        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            TupleQuery q = connection.prepareTupleQuery(QueryLanguage.SPARQL, sparql);
            q.setMaxExecutionTime(10);
            try (TupleQueryResult res = q.evaluate()) {
                while (res.hasNext()) {
                    BindingSet bs = res.next();
                    IRI s = (IRI) bs.getValue("s");
                    String label = bs.getValue("label").stringValue();
                    double score = labelScore(foldedQuery, queryWords, label);
                    if (score < 0.75) continue;
                    if (score > bestScore.getOrDefault(s, 0.0)) {
                        bestScore.put(s, score);
                        bestLabelOf.put(s, label);
                    }
                }
            }

            List<IRI> ranked = new ArrayList<>(bestScore.keySet());
            ranked.sort((a, b) -> Double.compare(bestScore.get(b), bestScore.get(a)));
            List<CandidateEntityDto> out = new ArrayList<>();
            IRI internal = internalCtx();
            for (IRI s : ranked.subList(0, Math.min(limit, ranked.size()))) {
                CandidateEntityDto m = new CandidateEntityDto();
                m.iri = s.stringValue();
                m.label = bestLabelOf.get(s);
                m.typeIris = readTypes(connection, s);
                boolean isInternal = connection.hasStatement(s, null, null, false, internal);
                m.dataSourceKind = DataSourceKind.of(isInternal);
                if (!isInternal) {
                    try (var st = connection.getStatements(s, null, null)) {
                        while (st.hasNext() && m.dataSourceShortName == null) {
                            Resource ctx = st.next().getContext();
                            if (ctx instanceof IRI g && !g.stringValue().equals(NamedGraphs.METADATA_GRAPH_IRI)) {
                                m.dataSourceShortName = dataSourceService.dataSourceShortNameOfGraph(g);
                            }
                        }
                    }
                }
                m.labelMatchScore = Math.round(bestScore.get(s) * 100) / 100.0;
                out.add(m);
            }
            return out;
        }
    }

    /** Label, types and source of one existing entity, read from the store; null if it does not exist. */
    public CandidateEntityDto matchOf(IRI subject) {
        requireProjectOpen();
        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            if (!connection.hasStatement(subject, null, null, false)) return null;
            CandidateEntityDto m = new CandidateEntityDto();
            m.iri = subject.stringValue();
            m.label = bestLabel(connection, subject);
            m.typeIris = readTypes(connection, subject);
            boolean isInternal = connection.hasStatement(subject, null, null, false, internalCtx());
            m.dataSourceKind = DataSourceKind.of(isInternal);
            if (!isInternal) {
                try (var st = connection.getStatements(subject, null, null)) {
                    while (st.hasNext() && m.dataSourceShortName == null) {
                        Resource ctx = st.next().getContext();
                        if (ctx instanceof IRI g && !g.stringValue().equals(NamedGraphs.METADATA_GRAPH_IRI)) {
                            m.dataSourceShortName = dataSourceService.dataSourceShortNameOfGraph(g);
                        }
                    }
                }
            }
            m.labelMatchScore = 1.0;
            return m;
        }
    }

    /** 1 for the same words, 0.9 when every query word appears, else a discounted mean best-word similarity. */
    private static double labelScore(String foldedQuery, Set<String> queryWords, String label) {
        List<String> labelWords = TextNormalizer.foldedTokens(label);
        if (labelWords.isEmpty()) return 0;
        if (String.join(" ", labelWords).equals(foldedQuery)) return 1.0;
        if (labelWords.containsAll(queryWords)) return 0.9;
        double sum = 0;
        for (String q : queryWords) {
            double best = 0;
            for (String w : labelWords) best = Math.max(best, TextNormalizer.levenshteinSimilarity(q, w));
            sum += best;
        }
        return (sum / queryWords.size()) * 0.85;
    }

}