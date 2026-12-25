package fr.cnrs.lacito.fieldarchive.controllers;

import fr.cnrs.lacito.fieldarchive.dtos.ApplicationPreferencesDto;
import fr.cnrs.lacito.fieldarchive.dtos.UpdateApplicationPreferencesRequest;
import fr.cnrs.lacito.fieldarchive.services.ApplicationPreferencesService;
import org.springframework.web.bind.annotation.*;

/** The application preferences (no project needed). */
@RestController
@RequestMapping("/preferences")
public class PreferencesController {

    private final ApplicationPreferencesService applicationPreferencesService;

    public PreferencesController(ApplicationPreferencesService applicationPreferencesService) {
        this.applicationPreferencesService = applicationPreferencesService;
    }

    @GetMapping
    public ApplicationPreferencesDto getApplicationPreferences() {
        return applicationPreferencesService.readApplicationPreferences();
    }

    @PutMapping
    public ApplicationPreferencesDto updateApplicationPreferences(@RequestBody UpdateApplicationPreferencesRequest request) {
        return applicationPreferencesService.updateApplicationPreferences(request);
    }
}
