package fr.cnrs.lacito.fieldarchive.services.files;

import fr.cnrs.lacito.fieldarchive.dtos.files.FileAssociationDtos.NewEntityDto;
import fr.cnrs.lacito.fieldarchive.dtos.files.FileDtos.FolderRole;
import org.eclipse.rdf4j.model.IRI;

import java.util.List;
import java.util.Set;

/**
 * One Instantiation, or one folder, to associate. Several plans of one change share a {@link PlannedEntity} when they
 * share an entity to create (one Activity for the files of a folder): it is created once.
 */
final class AssociationPlan {

    /** An entity of the chain: an existing one, or a new one whose IRI is given when it is written. */
    static final class PlannedEntity {
        final IRI existingIri;
        final NewEntityDto newEntity;
        IRI writtenIri;

        private PlannedEntity(IRI existingIri, NewEntityDto newEntity) {
            this.existingIri = existingIri;
            this.newEntity = newEntity;
        }

        static PlannedEntity existing(IRI iri) {
            return new PlannedEntity(iri, null);
        }

        static PlannedEntity create(NewEntityDto newEntity) {
            return new PlannedEntity(null, newEntity);
        }

        boolean isNew() {
            return existingIri == null;
        }
    }

    String definedFolderIri;
    List<String> relativePaths = List.of();
    /** Null for files. */
    FolderRole folderRole;
    Set<String> excludedRelativePaths = Set.of();
    PlannedEntity instantiation;
    PlannedEntity recordResource;
    PlannedEntity containingRecordResource;
    PlannedEntity event;
    /** Null: chosen from the type of the event. */
    String eventLinkPropertyIri;
    boolean areAlreadyIncludedFilesMoved;
    boolean isTranscription;
    /** The record resource of the recording that this one transcribes. */
    PlannedEntity transcribedRecordResource;
}
