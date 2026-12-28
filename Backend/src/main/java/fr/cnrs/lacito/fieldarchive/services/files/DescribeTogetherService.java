package fr.cnrs.lacito.fieldarchive.services.files;

import fr.cnrs.lacito.fieldarchive.dtos.files.FileAssociationDtos.DescribeTogetherRequest;
import fr.cnrs.lacito.fieldarchive.dtos.files.FileAssociationDtos.FileAssociationResultDto;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/** Describes several files in one change (files-page.md §3.5); the files that have an instantiation already are skipped. */
@Service
public class DescribeTogetherService {

    private final AssociationPlanner associationPlanner;
    private final FileAssociationService fileAssociationService;

    public DescribeTogetherService(AssociationPlanner associationPlanner, FileAssociationService fileAssociationService) {
        this.associationPlanner = associationPlanner;
        this.fileAssociationService = fileAssociationService;
    }

    public FileAssociationResultDto describeTogether(DescribeTogetherRequest request, boolean isDryRun) {
        AssociationPlanner.PlannedAssociations plannedAssociations = associationPlanner.planTogether(request);
        FileAssociationResultDto result = fileAssociationService.associateAll(plannedAssociations.plans(), isDryRun);
        int skippedFileCount = plannedAssociations.skippedPaths().size();
        if (skippedFileCount == 0) return result;
        List<String> warnings = new ArrayList<>(result.warnings());
        warnings.add(skippedFileCount == 1 ? "1 file is already described: it is left as it is." : skippedFileCount + " files are already described: they are left as they are.");
        return new FileAssociationResultDto(result.changeId(), result.outcomes(), result.createdEntities(), result.associatedFileCount(), result.movedFileCount(), result.identicalCopyCount(),
                result.associatedFolderCount(), warnings);
    }
}
