package fr.cnrs.lacito.fieldarchive.controllers;

import fr.cnrs.lacito.fieldarchive.dtos.CreateEntityRequest;
import fr.cnrs.lacito.fieldarchive.dtos.EntityDto;
import fr.cnrs.lacito.fieldarchive.dtos.EntitySummaryDto;
import fr.cnrs.lacito.fieldarchive.dtos.ReplaceInternalPartOfEntityRequest;
import fr.cnrs.lacito.fieldarchive.services.RdfEntityService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/entities")
public class EntityController {

    private final RdfEntityService rdfEntityService;

    public EntityController(RdfEntityService rdfEntityService) {
        this.rdfEntityService = rdfEntityService;
    }

    /** The entity summaries of the given types; without {@code typeIri}, the entities without rdf:type. */
    @GetMapping
    public List<EntitySummaryDto> listEntitySummaries(
            @RequestParam(value = "typeIri", required = false) List<String> typeIris,
            @RequestParam(value = "includeSubtypes", required = false, defaultValue = "false") boolean includeSubtypes) {

        if (typeIris == null || typeIris.isEmpty()) {
            return rdfEntityService.listUntypedEntitySummaries();
        }

        return rdfEntityService.listEntitySummariesOfTypes(typeIris, includeSubtypes);
    }

    /** One entity, its statements of every data source merged. */
    @GetMapping("/by-iri")
    public EntityDto getEntity(@RequestParam("iri") String entityIri) {
        return rdfEntityService.getEntity(entityIri);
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
}
