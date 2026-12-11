package fr.cnrs.lacito.fieldarchive.services.matching;

/** An unordered pair of two distinct data sources, stored in canonical order (shortNames sorted). */
public record SourcePair(String dataSourceShortNameA, String dataSourceShortNameB) {

    public static final String SEPARATOR = "⇄";

    public SourcePair {
        if (dataSourceShortNameA == null || dataSourceShortNameB == null || dataSourceShortNameA.equals(dataSourceShortNameB)) {
            throw new IllegalArgumentException("A data-source pair needs two different sources.");
        }
        if (dataSourceShortNameA.compareTo(dataSourceShortNameB) > 0) {
            String swap = dataSourceShortNameA;
            dataSourceShortNameA = dataSourceShortNameB;
            dataSourceShortNameB = swap;
        }
    }

    public static SourcePair of(String dataSourceShortNameX, String dataSourceShortNameY) {
        return new SourcePair(dataSourceShortNameX, dataSourceShortNameY);
    }

    public static SourcePair fromSourcePairKey(String sourcePairKey) {
        int separatorIndex = sourcePairKey.indexOf(SEPARATOR);
        if (separatorIndex < 0) throw new IllegalArgumentException("Not a pair key: " + sourcePairKey);
        return new SourcePair(sourcePairKey.substring(0, separatorIndex), sourcePairKey.substring(separatorIndex + SEPARATOR.length()));
    }

    public String sourcePairKey() {
        return dataSourceShortNameA + SEPARATOR + dataSourceShortNameB;
    }

    public boolean containsDataSource(String dataSourceShortName) {
        return dataSourceShortNameA.equals(dataSourceShortName) || dataSourceShortNameB.equals(dataSourceShortName);
    }

    public String otherDataSourceShortName(String dataSourceShortName) {
        return dataSourceShortNameA.equals(dataSourceShortName) ? dataSourceShortNameB : dataSourceShortNameA;
    }
}
