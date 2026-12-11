package fr.cnrs.lacito.fieldarchive.services.matching;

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
public class MatchingFileStore {

    public static final String FILE_NAME = "data_matching.json";

    private final ProjectJsonFile<MatchingFile> matchingJsonFile;

    public MatchingFileStore(ApplicationConfigurationDirectory applicationConfigurationDirectory) {
        this.matchingJsonFile = new ProjectJsonFile<>(applicationConfigurationDirectory, FILE_NAME, MatchingFile.class, MatchingFile::new);
    }

    public MatchingFile readMatchingFile(String projectName) {
        MatchingFile f = matchingJsonFile.read(projectName);
        if (f.links == null) f.links = new ArrayList<>();
        if (f.runs == null) f.runs = new java.util.LinkedHashMap<>();
        f.links.removeIf(l -> l == null || l.entityA == null || l.entityB == null || l.status == null);
        return f;
    }

    public void writeMatchingFile(String projectName, MatchingFile f) {
        matchingJsonFile.write(projectName, f);
    }

    public String lastUnreadableFileWarning() {
        return matchingJsonFile.lastUnreadableFileWarning();
    }

    // =========================
    //  Link helpers
    // =========================

    /** Key of an unordered pair of nodes (the canonical order is applied). */
    public static String nodePairKey(EntityNode x, EntityNode y) {
        boolean swap = x.dataSourceShortName().compareTo(y.dataSourceShortName()) > 0
                || x.dataSourceShortName().equals(y.dataSourceShortName()) && x.iri().compareTo(y.iri()) > 0;
        EntityNode a = swap ? y : x, b = swap ? x : y;
        return a.dataSourceShortName() + "\u0000" + a.iri() + "\u0000" + b.dataSourceShortName() + "\u0000" + b.iri();
    }

    public static String nodePairKey(MatchLink l) {
        return nodePairKey(EntityNode.of(l.entityA), EntityNode.of(l.entityB));
    }

    public static SourcePair sourcePairOf(MatchLink l) {
        return SourcePair.of(l.entityA.dataSourceShortName, l.entityB.dataSourceShortName);
    }

    /** Puts {@code a} and {@code b} in the canonical order of their pair. */
    public static void putNodesInSourcePairOrder(MatchLink l) {
        if (l.entityA.dataSourceShortName.compareTo(l.entityB.dataSourceShortName) > 0) {
            EntityNodeDto swap = l.entityA;
            l.entityA = l.entityB;
            l.entityB = swap;
        }
    }

    public static Optional<MatchLink> findLinkById(MatchingFile f, String linkId) {
        return f.links.stream().filter(l -> l.id.equals(linkId)).findFirst();
    }

    public static Optional<MatchLink> findLinkByNodes(MatchingFile f, EntityNode x, EntityNode y) {
        String key = nodePairKey(x, y);
        return f.links.stream().filter(l -> nodePairKey(l).equals(key)).findFirst();
    }
}
