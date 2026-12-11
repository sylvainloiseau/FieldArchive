package fr.cnrs.lacito.fieldarchive.controllers;

import fr.cnrs.lacito.fieldarchive.dtos.ImporterDtos.ImporterDto;
import fr.cnrs.lacito.fieldarchive.dtos.ImporterDtos.ImporterOptionDto;
import fr.cnrs.lacito.fieldarchive.dtos.ImporterDtos.ImporterCatalogDto;
import fr.cnrs.lacito.fieldarchive.dtos.ImporterDtos.PluginDirectoriesDto;
import fr.cnrs.lacito.fieldarchive.dtos.ImporterDtos.PluginProblemDto;
import fr.cnrs.lacito.fieldarchive.services.importer.Importer;
import fr.cnrs.lacito.fieldarchive.services.importer.ImporterRegistry;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.nio.file.Path;

/** The importers of external data sources: "Sync with an RDF file" and the plugins. No project needed. */
@RestController
@RequestMapping("/importers")
public class ImporterController {

    private final ImporterRegistry importerRegistry;

    public ImporterController(ImporterRegistry importerRegistry) {
        this.importerRegistry = importerRegistry;
    }

    @GetMapping
    public ImporterCatalogDto listImporters() {
        return toImporterCatalogDto(importerRegistry.snapshot());
    }

    /** Scans the plugin directories again (a plugin was added or removed). */
    @PostMapping("/rescan")
    public ImporterCatalogDto rescan() {
        return toImporterCatalogDto(importerRegistry.rescan());
    }

    private static ImporterCatalogDto toImporterCatalogDto(ImporterRegistry.ImporterCatalog importerCatalog) {
        return new ImporterCatalogDto(
                importerCatalog.importers().stream().map(ImporterController::toImporterDto).toList(),
                importerCatalog.problems().stream().map(pluginProblem -> new PluginProblemDto(pluginProblem.location(), pluginProblem.message(), pluginProblem.error())).toList(),
                new PluginDirectoriesDto(absolutePathOrNull(importerCatalog.bundledDirectory()), absolutePathOrNull(importerCatalog.userDirectory())));
    }

    private static ImporterDto toImporterDto(Importer importer) {
        return new ImporterDto(importer.id(), importer.label(), importer.description(),
                importer.options().stream().map(option -> new ImporterOptionDto(option.name(), option.description(), option.defaultValue())).toList(),
                importer.inputKind().name(), importer.origin().name(), importer.version(), absolutePathOrNull(importer.location()));
    }

    private static String absolutePathOrNull(Path path) {
        return path == null ? null : path.toAbsolutePath().toString();
    }
}
