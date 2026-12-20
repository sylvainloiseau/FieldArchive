package fr.cnrs.lacito.fieldarchive.services.sparql;

import com.fasterxml.jackson.core.type.TypeReference;
import fr.cnrs.lacito.fieldarchive.dtos.DemoQueryDto;
import fr.cnrs.lacito.fieldarchive.dtos.QueryPlaceholderDto;
import fr.cnrs.lacito.fieldarchive.utils.ProjectJsonFile;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The demo queries: sample queries shipped with the application, in {@code resources/sparql/demo-queries.json},
 * read once. A demo query is never saved under its own name: the user names it to save it.
 */
@Service
public class DemoQueryService {

    private static final Logger LOGGER = LoggerFactory.getLogger(DemoQueryService.class);

    public static final String DEMO_QUERIES_RESOURCE = "/sparql/demo-queries.json";

    /** A query placeholder in a SPARQL text: {@code {{name}}}. */
    public static final Pattern QUERY_PLACEHOLDER_PATTERN = Pattern.compile("\\{\\{([A-Za-z][A-Za-z0-9_]*)\\}\\}");

    private final List<DemoQueryDto> demoQueries;

    public DemoQueryService() {
        this.demoQueries = List.copyOf(readDemoQueries());
    }

    public List<DemoQueryDto> listDemoQueries() {
        return demoQueries;
    }

    /** The names of the placeholders of a SPARQL text, in order of first occurrence. */
    public static Set<String> placeholderNamesIn(String sparql) {
        Set<String> placeholderNames = new LinkedHashSet<>();
        if (sparql == null) return placeholderNames;
        Matcher placeholderMatcher = QUERY_PLACEHOLDER_PATTERN.matcher(sparql);
        while (placeholderMatcher.find()) placeholderNames.add(placeholderMatcher.group(1));
        return placeholderNames;
    }

    private static List<DemoQueryDto> readDemoQueries() {
        try (InputStream demoQueriesStream = DemoQueryService.class.getResourceAsStream(DEMO_QUERIES_RESOURCE)) {
            if (demoQueriesStream == null) {
                LOGGER.warn("No demo queries: {} is missing", DEMO_QUERIES_RESOURCE);
                return List.of();
            }
            List<DemoQueryDto> readDemoQueries = ProjectJsonFile.JSON_MAPPER.readValue(demoQueriesStream, new TypeReference<List<DemoQueryDto>>() {});
            for (DemoQueryDto demoQuery : readDemoQueries) {
                Set<String> declaredPlaceholderNames = new HashSet<>();
                for (QueryPlaceholderDto placeholder : Optional.ofNullable(demoQuery.placeholders()).orElse(List.of())) declaredPlaceholderNames.add(placeholder.name());
                for (String placeholderName : placeholderNamesIn(demoQuery.sparql())) {
                    if (!declaredPlaceholderNames.contains(placeholderName)) {
                        LOGGER.warn("Demo query {}: the placeholder {{{}}} is not declared", demoQuery.id(), placeholderName);
                    }
                }
            }
            return readDemoQueries;
        } catch (IOException e) {
            LOGGER.error("Cannot read the demo queries {}", DEMO_QUERIES_RESOURCE, e);
            return List.of();
        }
    }
}
