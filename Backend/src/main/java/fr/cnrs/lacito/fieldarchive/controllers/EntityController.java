package fr.cnrs.lacito.fieldarchive.controllers;

import fr.cnrs.lacito.fieldarchive.dtos.*;
import fr.cnrs.lacito.fieldarchive.services.IncomingStatementService;
import fr.cnrs.lacito.fieldarchive.services.RdfEntityService;
import fr.cnrs.lacito.fieldarchive.services.RelationEntityService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/entities")
public class EntityController {

    private final RdfEntityService rdfEntityService;
    private final RelationEntityService relationEntityService;
    private final IncomingStatementService incomingStatementService;

    public EntityController(RdfEntityService rdfEntityService, RelationEntityService relationEntityService,
                            IncomingStatementService incomingStatementService) {
        this.rdfEntityService = rdfEntityService;
        this.relationEntityService = relationEntityService;
        this.incomingStatementService = incomingStatementService;
    }

    /**
     * The entity summaries of the given types; without {@code typeIri}, the entities without rdf:type. With
     * {@code limit} (types given only), at most that many.
     */
    @GetMapping
    public List<EntitySummaryDto> listEntitySummaries(
            @RequestParam(value = "typeIri", required = false) List<String> typeIris,
            @RequestParam(value = "includeSubtypes", required = false, defaultValue = "false") boolean includeSubtypes,
            @RequestParam(value = "limit", required = false) Integer limit) {

        if (typeIris == null || typeIris.isEmpty()) {
            return rdfEntityService.listUntypedEntitySummaries();
        }

        return rdfEntityService.listEntitySummariesOfTypes(typeIris, includeSubtypes, limit == null ? null : Math.max(1, limit));
    }

    /** At most {@code limit} entities of the data sources, whatever their type. */
    @GetMapping("/of-any-type")
    public List<EntitySummaryDto> listEntitySummariesOfAnyType(@RequestParam("limit") int limit) {
        return rdfEntityService.listEntitySummariesOfAnyType(Math.max(1, Math.min(limit, 10_001)));
    }

    /**
     * Entities whose name matches {@code searchText}, best first; with one or several {@code typeIri}, of one of those
     * types or of a subtype.
     */
    @GetMapping("/search")
    public List<CandidateEntityDto> searchEntitiesByName(@RequestParam("searchText") String searchText,
                                                         @RequestParam(value = "typeIri", required = false) List<String> typeIris,
                                                         @RequestParam(value = "limit", required = false, defaultValue = "20") int limit) {
        return rdfEntityService.searchEntitiesByNameAmongTypes(searchText, typeIris == null ? List.of() : typeIris, Math.max(1, Math.min(limit, 100)));
    }

    /** One entity, its statements of every data source merged. */
    @GetMapping("/by-iri")
    public EntityDto getEntity(@RequestParam("iri") String entityIri) {
        return rdfEntityService.getEntity(entityIri);
    }

    /** One page of the values of a property that {@code GET /by-iri} only gives in part (the files an Instantiation includes). */
    @GetMapping("/by-iri/property-values")
    public EntityPropertyDto getPropertyValuePage(@RequestParam("iri") String entityIri,
                                                  @RequestParam("predicateIri") String predicateIri,
                                                  @RequestParam(value = "offset", required = false, defaultValue = "0") int offset,
                                                  @RequestParam(value = "limit", required = false, defaultValue = "" + RdfEntityService.DEFAULT_VALUE_PAGE_SIZE) int limit) {
        return rdfEntityService.getPropertyValuePage(entityIri, predicateIri, offset, limit);
    }

    /**
     * The incoming statements of an entity (the triples of the data sources whose object it is), grouped by predicate;
     * each group paged by {@code offset} and {@code limit}. With {@code predicateIri}, that predicate only.
     */
    @GetMapping("/by-iri/incoming-statements")
    public IncomingStatementsDto getIncomingStatements(@RequestParam("iri") String entityIri,
                                                       @RequestParam(value = "predicateIri", required = false) String predicateIri,
                                                       @RequestParam(value = "offset", required = false, defaultValue = "0") int offset,
                                                       @RequestParam(value = "limit", required = false, defaultValue = "" + IncomingStatementService.DEFAULT_STATEMENT_LIMIT) int limit) {
        return incomingStatementService.getIncomingStatements(entityIri, predicateIri, offset, limit);
    }

    /** Creates an entity, always in the internal data source of the open project. */
    @PostMapping
    public EntityDto createEntity(@RequestBody CreateEntityRequest request) {
        return rdfEntityService.createEntity(request);
    }

    /** Replaces the internal part of an entity (its statements in the internal data source). */
    @PutMapping("/by-iri")
    public EntityDto replaceInternalPartOfEntity(@RequestParam("iri") String entityIri,
                                                 @RequestBody ReplaceInternalPartOfEntityRequest request) {
        return rdfEntityService.replaceInternalPartOfEntity(entityIri, request);
    }

    /** Deletes the statements of an entity in the internal data source. */
    @DeleteMapping("/by-iri")
    public ResponseEntity<Void> deleteEntityFromInternalSource(@RequestParam("iri") String entityIri) {
        rdfEntityService.deleteEntityFromInternalSource(entityIri);
        return ResponseEntity.noContent().build();
    }

    /** Creates a relation entity (its type and the entities it links), in the internal data source. */
    @PostMapping("/relations")
    public EntityDto createRelation(@RequestBody CreateRelationRequest request) {
        return relationEntityService.createRelation(request);
    }

    /** Replaces an internal direct link by a relation entity of its class; answers the relation. */
    @PostMapping("/relations/from-direct-link")
    public EntityDto turnDirectLinkIntoRelation(@RequestBody DirectLinkToRelationRequest request) {
        return relationEntityService.turnDirectLinkIntoRelation(request);
    }

    /**
     * Replaces a relation entity by direct links of its class's equivalent property; with {@code dryRun},
     * only says what would be written and lost.
     */
    @PostMapping("/relations/to-direct-links")
    public RelationToDirectLinksResultDto turnRelationIntoDirectLinks(@RequestParam("iri") String relationIri,
                                                                      @RequestParam(value = "fromEntityIri", required = false) String fromEntityIri,
                                                                      @RequestParam(value = "dryRun", required = false, defaultValue = "false") boolean isDryRun) {
        return relationEntityService.turnRelationIntoDirectLinks(relationIri, fromEntityIri, isDryRun);
    }
}
