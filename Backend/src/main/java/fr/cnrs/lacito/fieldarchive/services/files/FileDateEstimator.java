package fr.cnrs.lacito.fieldarchive.services.files;

import fr.cnrs.lacito.fieldarchive.dtos.files.FileDtos.EstimatedDateDto;
import fr.cnrs.lacito.fieldarchive.dtos.files.FileDtos.FileDateOrigin;
import fr.cnrs.lacito.fieldarchive.dtos.files.FileDtos.FileNameDateFormat;

import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The date of the recording that a file holds, from the most to the least reliable: its name, its inside, the name of
 * its folder, then the older of its creation and modification dates (a copy changes them).
 */
public final class FileDateEstimator {

    private static final Pattern EIGHT_DIGIT_DATE = Pattern.compile("(?<!\\d)(\\d{4})([-_. ]?)(\\d{2})\\2(\\d{2})(?!\\d)");
    private static final Pattern SIX_DIGIT_DATE = Pattern.compile("(?<!\\d)(\\d{2})([-_. ]?)(\\d{2})\\2(\\d{2})(?!\\d)");
    /** The dates that devices give when their clock was never set. */
    private static final List<LocalDate> DEFAULT_DATES_OF_DEVICES = List.of(LocalDate.of(1970, 1, 1), LocalDate.of(1980, 1, 1), LocalDate.of(2000, 1, 1));
    private static final LocalDate EARLIEST_POSSIBLE_DATE = LocalDate.of(1970, 1, 1);

    private FileDateEstimator() {}

    /** Neither before 1970, nor in the future, nor the default date of a device. */
    public static boolean isPossibleDate(LocalDate date) {
        return !date.isBefore(EARLIEST_POSSIBLE_DATE) && !date.isAfter(LocalDate.now().plusDays(1)) && !DEFAULT_DATES_OF_DEVICES.contains(date);
    }

    /** The first date written in a name. Six digits are ambiguous: read only when their order is given. */
    public static LocalDate dateInName(String name, FileNameDateFormat fileNameDateFormat) {
        Matcher eightDigits = EIGHT_DIGIT_DATE.matcher(name);
        while (eightDigits.find()) {
            LocalDate date = possibleDateOrNull(number(eightDigits, 1), number(eightDigits, 3), number(eightDigits, 4));
            if (date != null) return date;
        }
        if (fileNameDateFormat == null) return null;
        Matcher sixDigits = SIX_DIGIT_DATE.matcher(name);
        while (sixDigits.find()) {
            int first = number(sixDigits, 1);
            int second = number(sixDigits, 3);
            int third = number(sixDigits, 4);
            LocalDate date = switch (fileNameDateFormat) {
                case YYMMDD -> possibleDateOrNull(yearOfTwoDigits(first), second, third);
                case DDMMYY -> possibleDateOrNull(yearOfTwoDigits(third), second, first);
                case MMDDYY -> possibleDateOrNull(yearOfTwoDigits(third), first, second);
            };
            if (date != null) return date;
        }
        return null;
    }

    private static int number(Matcher matcher, int group) {
        return Integer.parseInt(matcher.group(group));
    }

    private static int yearOfTwoDigits(int twoDigits) {
        return 2000 + twoDigits > Year.now().getValue() ? 1900 + twoDigits : 2000 + twoDigits;
    }

    private static LocalDate possibleDateOrNull(int year, int month, int day) {
        try {
            LocalDate date = LocalDate.of(year, month, day);
            // a default date of a device is a real one when it is written in a name
            return date.isBefore(EARLIEST_POSSIBLE_DATE) || date.isAfter(LocalDate.now().plusDays(1)) ? null : date;
        } catch (DateTimeException notADate) {
            return null;
        }
    }

    /** @param dateInside read by {@code EmbeddedMetadataReader}; null when none */
    public static List<EstimatedDateDto> estimatedDatesOf(String relativePath, LocalDate dateInside, Instant createdAt, Instant modifiedAt, FileNameDateFormat fileNameDateFormat) {
        List<EstimatedDateDto> estimatedDates = new ArrayList<>();
        add(estimatedDates, dateInName(RelativePath.nameOf(relativePath), fileNameDateFormat), FileDateOrigin.FILE_NAME);
        add(estimatedDates, dateInside, FileDateOrigin.INSIDE_FILE);
        String parentRelativePath = RelativePath.parentOf(relativePath);
        if (parentRelativePath != null && !parentRelativePath.isEmpty()) {
            add(estimatedDates, dateInName(RelativePath.nameOf(parentRelativePath), fileNameDateFormat), FileDateOrigin.FOLDER_NAME);
        }
        LocalDate createdOn = createdAt == null ? null : createdAt.atZone(ZoneId.systemDefault()).toLocalDate();
        LocalDate modifiedOn = modifiedAt == null ? null : modifiedAt.atZone(ZoneId.systemDefault()).toLocalDate();
        if (createdOn != null && !isPossibleDate(createdOn)) createdOn = null;
        if (modifiedOn != null && !isPossibleDate(modifiedOn)) modifiedOn = null;
        boolean isModifiedFirst = createdOn == null || modifiedOn != null && modifiedOn.isBefore(createdOn);
        if (isModifiedFirst) add(estimatedDates, modifiedOn, FileDateOrigin.MODIFIED);
        add(estimatedDates, createdOn, FileDateOrigin.CREATED);
        if (!isModifiedFirst) add(estimatedDates, modifiedOn, FileDateOrigin.MODIFIED);
        return estimatedDates;
    }

    private static void add(List<EstimatedDateDto> estimatedDates, LocalDate date, FileDateOrigin origin) {
        if (date != null) estimatedDates.add(new EstimatedDateDto(date.toString(), origin));
    }

    /** The name and the inside of the file differ by more than one day: the clock of the recorder was probably wrong. */
    public static boolean isDoubtful(List<EstimatedDateDto> estimatedDates) {
        LocalDate dateInName = dateOf(estimatedDates, FileDateOrigin.FILE_NAME);
        LocalDate dateInside = dateOf(estimatedDates, FileDateOrigin.INSIDE_FILE);
        return dateInName != null && dateInside != null && Math.abs(ChronoUnit.DAYS.between(dateInName, dateInside)) > 1;
    }

    private static LocalDate dateOf(List<EstimatedDateDto> estimatedDates, FileDateOrigin origin) {
        return estimatedDates.stream().filter(estimatedDate -> estimatedDate.origin() == origin).map(estimatedDate -> LocalDate.parse(estimatedDate.date())).findFirst().orElse(null);
    }
}
