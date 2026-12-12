package fr.cnrs.lacito.fieldarchive.services.matching;

import fr.cnrs.lacito.fieldarchive.utils.BackedUpProjectFile;
import fr.cnrs.lacito.fieldarchive.dtos.matching.EntityNodeDto;
import fr.cnrs.lacito.fieldarchive.dtos.matching.MatchLink;
import fr.cnrs.lacito.fieldarchive.services.matching.SourcePair;
import fr.cnrs.lacito.fieldarchive.services.matching.EntityNode;
import fr.cnrs.lacito.fieldarchive.utils.ProjectJsonFile;
import fr.cnrs.lacito.fieldarchive.utils.ApplicationConfigurationDirectory;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Optional;

/** Reads and writes {@code data_matching.json}; link helpers shared by the services. */
@Component
public class MatchingFileStore implements BackedUpProjectFile {

    public static final String FILE_NAME = "data_matching.json";

    private final ProjectJsonFile<MatchingFile> matchingJsonFile;

    public MatchingFileStore(ApplicationConfigurationDirectory applicationConfigurationDirectory) {
        this.matchingJsonFile = new ProjectJsonFile<>(applicationConfigurationDirectory, FILE_NAME, MatchingFile.class, MatchingFile::new);
    }

    public MatchingFile readMatchingFile(String projectName) {
        MatchingFile matchingFile = matchingJsonFile.read(projectName);
        if (matchingFile.links == null) matchingFile.links = new ArrayList<>();
        if (matchingFile.runs == null) matchingFile.runs = new java.util.LinkedHashMap<>();
        matchingFile.links.removeIf(link -> link == null || link.entityA == null || link.entityB == null || link.status == null);
        return matchingFile;
    }

    public void writeMatchingFile(String projectName, MatchingFile matchingFile) {
        matchingJsonFile.write(projectName, matchingFile);
    }

    public String lastUnreadableFileWarning() {
        return matchingJsonFile.lastUnreadableFileWarning();
    }

    // =========================
    //  Backups
    // =========================

    @Override
    public String fileName() {
        return FILE_NAME;
    }

    @Override
    public byte[] rawBytesOrNull(String projectName) throws java.io.IOException {
        return matchingJsonFile.rawBytesOrNull(projectName);
    }

    @Override
    public void restoreFromBackup(String projectName, byte[] fileBytes) throws java.io.IOException {
        matchingJsonFile.restoreFromBackup(projectName, fileBytes);
    }

    // =========================
    //  Link helpers
    // =========================

    /** Key of an unordered pair of nodes (the canonical order is applied). */
    public static String nodePairKey(EntityNode nodeX, EntityNode nodeY) {
        boolean isSwapped = nodeX.dataSourceShortName().compareTo(nodeY.dataSourceShortName()) > 0
                || nodeX.dataSourceShortName().equals(nodeY.dataSourceShortName()) && nodeX.iri().compareTo(nodeY.iri()) > 0;
        EntityNode firstNode = isSwapped ? nodeY : nodeX, secondNode = isSwapped ? nodeX : nodeY;
        return firstNode.dataSourceShortName() + "\u0000" + firstNode.iri() + "\u0000" + secondNode.dataSourceShortName() + "\u0000" + secondNode.iri();
    }

    public static String nodePairKey(MatchLink link) {
        return nodePairKey(EntityNode.of(link.entityA), EntityNode.of(link.entityB));
    }

    public static SourcePair sourcePairOf(MatchLink link) {
        return SourcePair.of(link.entityA.dataSourceShortName, link.entityB.dataSourceShortName);
    }

    /** Puts {@code a} and {@code b} in the canonical order of their pair. */
    public static void putNodesInSourcePairOrder(MatchLink link) {
        if (link.entityA.dataSourceShortName.compareTo(link.entityB.dataSourceShortName) > 0) {
            EntityNodeDto swap = link.entityA;
            link.entityA = link.entityB;
            link.entityB = swap;
        }
    }

    public static Optional<MatchLink> findLinkById(MatchingFile matchingFile, String linkId) {
        return matchingFile.links.stream().filter(link -> link.id.equals(linkId)).findFirst();
    }

    public static Optional<MatchLink> findLinkByNodes(MatchingFile matchingFile, EntityNode nodeX, EntityNode nodeY) {
        String nodePairKey = nodePairKey(nodeX, nodeY);
        return matchingFile.links.stream().filter(link -> nodePairKey(link).equals(nodePairKey)).findFirst();
    }
}
