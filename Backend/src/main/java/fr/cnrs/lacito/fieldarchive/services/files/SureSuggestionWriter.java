package fr.cnrs.lacito.fieldarchive.services.files;

import fr.cnrs.lacito.fieldarchive.dtos.files.FileAssociationDtos.FileAssociationResultDto;
import fr.cnrs.lacito.fieldarchive.dtos.files.FileAssociationDtos.SureSuggestionDto;
import fr.cnrs.lacito.fieldarchive.dtos.files.FileAssociationDtos.SureSuggestionKind;
import fr.cnrs.lacito.fieldarchive.services.files.AssociationPlan.PlannedEntity;
import org.eclipse.rdf4j.model.impl.SimpleValueFactory;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/** Writes several sure suggestions as one change. */
@Component
public class SureSuggestionWriter {

    private final AssociationPlanner associationPlanner;
    private final FileAssociationService fileAssociationService;

    public SureSuggestionWriter(AssociationPlanner associationPlanner, FileAssociationService fileAssociationService) {
        this.associationPlanner = associationPlanner;
        this.fileAssociationService = fileAssociationService;
    }

    public FileAssociationResultDto write(String definedFolderIri, List<SureSuggestionDto> suggestions, boolean isDryRun) {
        List<AssociationPlan> plans = new ArrayList<>();
        List<String> transcriptionPaths = new ArrayList<>();
        List<String> newSplitRecordingPaths = new ArrayList<>();
        for (SureSuggestionDto suggestion : suggestions) {
            if (suggestion.kind() == SureSuggestionKind.TRANSCRIPTION) transcriptionPaths.addAll(suggestion.relativePaths());
            else if (suggestion.entity() == null) newSplitRecordingPaths.addAll(suggestion.relativePaths());
            else {
                AssociationPlan plan = new AssociationPlan();
                plan.definedFolderIri = definedFolderIri;
                plan.relativePaths = suggestion.relativePaths();
                plan.instantiation = PlannedEntity.existing(SimpleValueFactory.getInstance().createIRI(suggestion.entity().iri()));
                plans.add(plan);
            }
        }
        // together: a transcription of a split recording accepted at the same time finds its Record
        if (!newSplitRecordingPaths.isEmpty() || !transcriptionPaths.isEmpty()) {
            List<String> relativePaths = new ArrayList<>(newSplitRecordingPaths);
            relativePaths.addAll(transcriptionPaths);
            plans.addAll(associationPlanner.planSureSuggestions(definedFolderIri, relativePaths));
        }
        return fileAssociationService.associateAll(plans, isDryRun);
    }
}
