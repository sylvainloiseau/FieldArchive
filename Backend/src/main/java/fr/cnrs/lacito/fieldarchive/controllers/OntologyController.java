package fr.cnrs.lacito.fieldarchive.controllers;

import fr.cnrs.lacito.fieldarchive.dtos.OntologyCatalogEntryDto;
import fr.cnrs.lacito.fieldarchive.services.OntologyService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/ontologies")
public class OntologyController {

    private final OntologyService ontologyService;

    public OntologyController(OntologyService ontologyService) {
        this.ontologyService = ontologyService;
    }

    /** The ontology catalog, keyed by namespace: what drives the TypeNavigator and the entity editor. */
    @GetMapping("/catalog")
    public Map<String, OntologyCatalogEntryDto> getOntologyCatalog() {
        return ontologyService.getOntologyCatalog();
    }
}
