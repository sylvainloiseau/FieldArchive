package fr.cnrs.lacito.fieldarchive.services.files;

import fr.cnrs.lacito.fieldarchive.dtos.files.FileDtos.*;
import fr.cnrs.lacito.fieldarchive.services.files.DescribableEntityIndex.DescribableEntity;
import fr.cnrs.lacito.fieldarchive.services.files.FileAssociationIndex.FileEntity;
import fr.cnrs.lacito.fieldarchive.services.files.properties.EmbeddedMetadataReader;
import org.springframework.stereotype.Service;

import java.util.*;

/**
 * The CSV report of a defined folder (files-page.md §3.9): one line per file, with the entities that describe it, and
 * the entities without file if asked. It never contains an absolute path.
 */
@Service
public class FileReportService {

    private static final List<String> HEADERS = List.of("Defined folder", "Relative path", "File name", "Kind", "Size in bytes", "Format", "SHA-256", "State", "Data source",
            "Instantiation", "Instantiation IRI", "Record", "Record IRI", "Event", "Event IRI", "Event date");

    private final FolderItemService folderItemService;
    private final FileIndexService fileIndexService;
    private final DefinedFolderStore definedFolderStore;
    private final FolderScanService folderScanService;

    public FileReportService(FolderItemService folderItemService, FileIndexService fileIndexService, DefinedFolderStore definedFolderStore, FolderScanService folderScanService) {
        this.folderItemService = folderItemService;
        this.fileIndexService = fileIndexService;
        this.definedFolderStore = definedFolderStore;
        this.folderScanService = folderScanService;
    }

    /** @param query the filters of the page; its view, page and folder are ignored. Without association state, the missing files are added. */
    public String writeReport(FolderItemQuery query, boolean areEntitiesWithoutFileIncluded) {
        DefinedFolderStore.StoredDefinedFolder definedFolder = definedFolderStore.getDefinedFolder(query.definedFolderIri());
        if (folderScanService.snapshotOf(query.definedFolderIri()) == null) folderScanService.scanAndWait(definedFolder);
        FileIndexService.FileIndexes indexes = fileIndexService.currentIndexes();

        StringBuilder report = new StringBuilder("\uFEFF"); // spreadsheets read UTF-8 with it
        appendLine(report, HEADERS);
        List<FolderItemDto> files = new ArrayList<>(allFilesOf(query, query.associationState()));
        if (query.associationState() == null && !query.hasFilter()) files.addAll(allFilesOf(query, AssociationState.MISSING));
        for (FolderItemDto file : files) {
            FileEntity fileEntity = indexes.associations().filesAt(query.definedFolderIri(), file.relativePath()).stream().findFirst().orElse(null);
            String state = file.integrity() == FileIntegrity.ALTERED ? "altered" : switch (file.associationState()) {
                case ASSOCIATED -> "associated";
                case NOT_ASSOCIATED -> "to associate";
                case MISSING -> "missing";
            };
            List<String> valuesOfFile = Arrays.asList(definedFolder.name(), file.relativePath(), file.name(), file.mediaKind() == null ? "" : file.mediaKind().name().toLowerCase(Locale.ROOT).replace('_', ' '),
                    file.sizeInBytes() == null ? "" : file.sizeInBytes().toString(), EmbeddedMetadataReader.mimeTypeOfName(file.name()), fileEntity == null || fileEntity.checksum == null ? "" : fileEntity.checksum, state);
            if (file.associations().isEmpty()) appendLine(report, joined(valuesOfFile, valuesOfChain(null, null, List.of(), List.of())));
            for (ItemAssociationDto association : file.associations()) {
                appendLine(report, joined(valuesOfFile, valuesOfChain(association.dataSourceShortName(), association.describedEntity(), association.recordResources(), association.events())));
            }
        }
        if (areEntitiesWithoutFileIncluded) {
            ItemAssociationReader reader = new ItemAssociationReader(indexes, null);
            for (DescribableEntity instantiation : EntityWithoutFileService.instantiationsWithoutFile(indexes)) {
                appendLine(report, joined(List.of("", "", "", "", "", "", "", "without file"), valuesOfChain(instantiation.dataSourceShortName(), instantiation.toDto(),
                        reader.recordResourcesOf(instantiation.iri()), reader.eventsOfInstantiation(instantiation.iri()))));
            }
        }
        return report.toString();
    }

    private List<FolderItemDto> allFilesOf(FolderItemQuery query, AssociationState associationState) {
        List<FolderItemDto> files = new ArrayList<>();
        FolderItemPageDto page;
        do {
            page = folderItemService.listItems(new FolderItemQuery(query.definedFolderIri(), FolderItemView.LIST, "", associationState, FolderItemKind.FILE, query.mediaKind(), query.extension(),
                    query.createdFrom(), query.createdTo(), query.modifiedFrom(), query.modifiedTo(), query.nameText(), null, null, files.size(), FolderItemQuery.MAXIMUM_LIMIT));
            files.addAll(page.items());
        } while (!page.items().isEmpty() && files.size() < page.totalCount());
        return files;
    }

    private static List<String> valuesOfChain(String dataSourceShortName, DescribedEntityDto instantiation, List<DescribedEntityDto> recordResources, List<DescribedEntityDto> events) {
        return List.of(dataSourceShortName == null ? "" : dataSourceShortName, instantiation == null ? "" : instantiation.name(), instantiation == null ? "" : instantiation.iri(),
                String.join(" | ", recordResources.stream().map(DescribedEntityDto::name).toList()), String.join(" | ", recordResources.stream().map(DescribedEntityDto::iri).toList()),
                String.join(" | ", events.stream().map(DescribedEntityDto::name).toList()), String.join(" | ", events.stream().map(DescribedEntityDto::iri).toList()),
                String.join(" | ", events.stream().map(DescribedEntityDto::date).filter(Objects::nonNull).toList()));
    }

    private static List<String> joined(List<String> valuesOfFile, List<String> valuesOfChain) {
        List<String> values = new ArrayList<>(valuesOfFile);
        values.addAll(valuesOfChain);
        return values;
    }

    private static void appendLine(StringBuilder report, List<String> values) {
        report.append(String.join(",", values.stream().map(FileReportService::csvValueOf).toList())).append("\r\n");
    }

    /** Quoted when needed. A value that a spreadsheet would run as a formula (a file named "=…") gets an apostrophe. */
    private static String csvValueOf(String value) {
        String text = value == null ? "" : value;
        if (!text.isEmpty() && "=+-@\t".indexOf(text.charAt(0)) >= 0) text = "'" + text;
        return text.matches("(?s).*[\",;\\r\\n].*") ? "\"" + text.replace("\"", "\"\"") + "\"" : text;
    }
}
