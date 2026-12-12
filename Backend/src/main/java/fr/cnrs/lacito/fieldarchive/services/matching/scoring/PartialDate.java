package fr.cnrs.lacito.fieldarchive.services.matching.scoring;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parses the date forms met in the data into a {@link DateInterval}: {@code YYYY},
 * {@code YYYY-MM}, {@code YYYY-MM-DD} (the lexical forms of xsd:gYear, xsd:gYearMonth,
 * xsd:date), an xsd:dateTime (its date part), each with an optional timezone (ignored), and an
 * ISO/EDTF interval {@code start/end}. Anything else is not a date.
 */
public final class PartialDate {

    private static final Pattern YEAR = Pattern.compile("^(\\d{4})$");
    private static final Pattern YEAR_MONTH = Pattern.compile("^(\\d{4})-(\\d{2})$");
    private static final Pattern DAY = Pattern.compile("^(\\d{4})-(\\d{2})-(\\d{2})$");
    private static final Pattern DATE_TIME = Pattern.compile("^(\\d{4}-\\d{2}-\\d{2})T.*$");
    private static final Pattern TIMEZONE = Pattern.compile("(?<=\\d)(Z|[+-]\\d{2}:\\d{2})$");

    private PartialDate() {}

    public static Optional<DateInterval> parse(String value) {
        if (value == null) return Optional.empty();
        String trimmed = value.trim();
        if (trimmed.isEmpty()) return Optional.empty();
        int slashIndex = trimmed.indexOf('/');
        if (slashIndex > 0) {
            Optional<DateInterval> startDate = parseSingle(trimmed.substring(0, slashIndex));
            Optional<DateInterval> endDate = parseSingle(trimmed.substring(slashIndex + 1));
            if (startDate.isEmpty() || endDate.isEmpty() || startDate.get().start().isAfter(endDate.get().end())) return Optional.empty();
            boolean isDayPrecise = startDate.get().isDayPrecise() && startDate.get().equals(endDate.get());
            return Optional.of(new DateInterval(startDate.get().start(), endDate.get().end(), isDayPrecise));
        }
        return parseSingle(trimmed);
    }

    private static Optional<DateInterval> parseSingle(String rawDate) {
        String dateText = rawDate.trim();
        Matcher dateTimeMatcher = DATE_TIME.matcher(dateText);
        if (dateTimeMatcher.matches()) dateText = dateTimeMatcher.group(1);
        dateText = TIMEZONE.matcher(dateText).replaceFirst("");
        try {
            Matcher matcher = DAY.matcher(dateText);
            if (matcher.matches()) {
                LocalDate day = LocalDate.of(Integer.parseInt(matcher.group(1)), Integer.parseInt(matcher.group(2)), Integer.parseInt(matcher.group(3)));
                return Optional.of(new DateInterval(day, day, true));
            }
            matcher = YEAR_MONTH.matcher(dateText);
            if (matcher.matches()) {
                YearMonth yearMonth = YearMonth.of(Integer.parseInt(matcher.group(1)), Integer.parseInt(matcher.group(2)));
                return Optional.of(new DateInterval(yearMonth.atDay(1), yearMonth.atEndOfMonth(), false));
            }
            matcher = YEAR.matcher(dateText);
            if (matcher.matches()) {
                int year = Integer.parseInt(matcher.group(1));
                return Optional.of(new DateInterval(LocalDate.of(year, 1, 1), LocalDate.of(year, 12, 31), false));
            }
        } catch (DateTimeException e) {
            return Optional.empty();
        }
        return Optional.empty();
    }
}
