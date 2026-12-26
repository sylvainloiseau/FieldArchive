package fr.cnrs.lacito.fieldarchive.services.files.properties;

import com.drew.imaging.ImageMetadataReader;
import com.drew.metadata.Directory;
import com.drew.metadata.Metadata;
import com.drew.metadata.avi.AviDirectory;
import com.drew.metadata.exif.ExifIFD0Directory;
import com.drew.metadata.exif.ExifSubIFDDirectory;
import com.drew.metadata.file.FileTypeDirectory;
import com.drew.metadata.mov.QuickTimeDirectory;
import com.drew.metadata.mov.media.QuickTimeVideoDirectory;
import com.drew.metadata.mp4.Mp4Directory;
import com.drew.metadata.mp4.media.Mp4VideoDirectory;
import fr.cnrs.lacito.fieldarchive.core.PartialDate;
import fr.cnrs.lacito.fieldarchive.dtos.files.FileDtos.TechnicalPropertyDto;
import fr.cnrs.lacito.fieldarchive.dtos.files.MediaKind;
import fr.cnrs.lacito.fieldarchive.services.files.FileDateEstimator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;

/**
 * What a media file says about itself: its date, its format, its duration or its resolution. A damaged or unknown file
 * says nothing and never fails. Each answer is kept as long as the size and the modification date of the file.
 */
@Component
public class EmbeddedMetadataReader {

    private static final Logger LOGGER = LoggerFactory.getLogger(EmbeddedMetadataReader.class);
    private static final int MAXIMUM_CACHED_FILE_COUNT = 20_000;

    /** @param date the recording or shooting date, in the time zone of this computer; null when absent or impossible */
    public record EmbeddedMetadata(LocalDate date, String mimeType, List<TechnicalPropertyDto> technicalProperties) {}

    private record FileState(String path, long sizeInBytes, long modifiedAtMillis) {}

    private final Map<FileState, EmbeddedMetadata> metadataByFileState = Collections.synchronizedMap(new LinkedHashMap<>(256, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<FileState, EmbeddedMetadata> eldestEntry) {
            return size() > MAXIMUM_CACHED_FILE_COUNT;
        }
    });

    /** The media type that the extension gives, without opening the file; "" when unknown. */
    public static String mimeTypeOfName(String fileName) {
        String mimeType = MimeTypes.ofFileName(fileName);
        return mimeType == null ? "" : mimeType;
    }

    public EmbeddedMetadata read(Path path) {
        String mimeTypeOfExtension = MimeTypes.ofFileName(path.getFileName().toString());
        EmbeddedMetadata noMetadata = new EmbeddedMetadata(null, mimeTypeOfExtension, List.of());
        FileState fileState;
        try {
            BasicFileAttributes attributes = Files.readAttributes(path, BasicFileAttributes.class);
            fileState = new FileState(path.toString(), attributes.size(), attributes.lastModifiedTime().toMillis());
        } catch (Exception unreadableFile) {
            return noMetadata;
        }
        EmbeddedMetadata cachedMetadata = metadataByFileState.get(fileState);
        if (cachedMetadata != null) return cachedMetadata;
        EmbeddedMetadata metadata = noMetadata;
        if (fileState.sizeInBytes > 0) {
            try {
                metadata = readContent(path, mimeTypeOfExtension);
            } catch (Exception | StackOverflowError unreadableContent) {
                LOGGER.debug("No metadata read in {}: {}", path.getFileName(), unreadableContent.toString());
            }
        }
        metadataByFileState.put(fileState, metadata);
        return metadata;
    }

    private static EmbeddedMetadata readContent(Path path, String mimeTypeOfExtension) throws Exception {
        MediaKind mediaKind = MediaKind.ofFileName(path.getFileName().toString());
        if ("audio/wav".equals(mimeTypeOfExtension)) return readWaveFile(path, mimeTypeOfExtension);
        if (mediaKind != MediaKind.STILL_IMAGE && mediaKind != MediaKind.VIDEO && !"audio/mp4".equals(mimeTypeOfExtension)) {
            return new EmbeddedMetadata(null, mimeTypeOfExtension, List.of());
        }
        Metadata metadata = ImageMetadataReader.readMetadata(path.toFile());
        FileTypeDirectory fileTypeDirectory = metadata.getFirstDirectoryOfType(FileTypeDirectory.class);
        String detectedMimeType = fileTypeDirectory == null ? null : fileTypeDirectory.getString(FileTypeDirectory.TAG_DETECTED_FILE_MIME_TYPE);
        return new EmbeddedMetadata(dateOf(metadata), detectedMimeType == null || detectedMimeType.isBlank() ? mimeTypeOfExtension : detectedMimeType, technicalPropertiesOf(metadata));
    }

    private static EmbeddedMetadata readWaveFile(Path path, String mimeType) throws Exception {
        WaveFileReader.WaveFile waveFile = WaveFileReader.read(path);
        if (waveFile == null) return new EmbeddedMetadata(null, mimeType, List.of());
        LocalDate date = possibleDayOf(waveFile.broadcastDate());
        if (date == null) date = possibleDayOf(waveFile.creationDate());
        List<TechnicalPropertyDto> technicalProperties = new ArrayList<>();
        addDuration(technicalProperties, waveFile.durationInSeconds());
        if (waveFile.sampleRate() > 0) {
            technicalProperties.add(new TechnicalPropertyDto("Sampling", String.format(Locale.ROOT, "%.1f kHz, %d bits, %s", waveFile.sampleRate() / 1000.0, waveFile.bitsPerSample(),
                    waveFile.channelCount() == 1 ? "mono" : waveFile.channelCount() == 2 ? "stereo" : waveFile.channelCount() + " channels")));
        }
        return new EmbeddedMetadata(date, mimeType, technicalProperties);
    }

    /** "2013-11-09", also written "2013:11:09" or "2013/11/09" by some recorders, with a time after it or not. */
    private static LocalDate possibleDayOf(String dateText) {
        if (dateText == null) return null;
        String day = dateText.length() >= 10 ? dateText.substring(0, 10).replaceAll("[:/._ ]", "-") : dateText;
        return PartialDate.parse(day).filter(date -> date.isDayPrecise()).map(date -> date.start()).filter(FileDateEstimator::isPossibleDate).orElse(null);
    }

    private static LocalDate dateOf(Metadata metadata) {
        TimeZone timeZone = TimeZone.getDefault();
        List<Date> dates = new ArrayList<>();
        for (ExifSubIFDDirectory directory : metadata.getDirectoriesOfType(ExifSubIFDDirectory.class)) {
            dates.add(directory.getDateOriginal(timeZone));
            dates.add(directory.getDateDigitized(timeZone));
        }
        for (ExifIFD0Directory directory : metadata.getDirectoriesOfType(ExifIFD0Directory.class)) dates.add(directory.getDate(ExifIFD0Directory.TAG_DATETIME, timeZone));
        // written in UTC, converted to the time zone of the computer
        for (Mp4Directory directory : metadata.getDirectoriesOfType(Mp4Directory.class)) dates.add(directory.getDate(Mp4Directory.TAG_CREATION_TIME));
        for (QuickTimeDirectory directory : metadata.getDirectoriesOfType(QuickTimeDirectory.class)) dates.add(directory.getDate(QuickTimeDirectory.TAG_CREATION_TIME));
        for (AviDirectory directory : metadata.getDirectoriesOfType(AviDirectory.class)) dates.add(directory.getDate(AviDirectory.TAG_DATETIME_ORIGINAL, timeZone));
        return dates.stream().filter(Objects::nonNull).map(date -> date.toInstant().atZone(ZoneId.systemDefault()).toLocalDate())
                .filter(FileDateEstimator::isPossibleDate).findFirst().orElse(null);
    }

    private static List<TechnicalPropertyDto> technicalPropertiesOf(Metadata metadata) {
        List<TechnicalPropertyDto> technicalProperties = new ArrayList<>();
        Double durationInSeconds = null;
        for (Mp4Directory directory : metadata.getDirectoriesOfType(Mp4Directory.class)) if (durationInSeconds == null) durationInSeconds = directory.getDoubleObject(Mp4Directory.TAG_DURATION_SECONDS);
        for (QuickTimeDirectory directory : metadata.getDirectoriesOfType(QuickTimeDirectory.class)) {
            if (durationInSeconds == null) durationInSeconds = directory.getDoubleObject(QuickTimeDirectory.TAG_DURATION_SECONDS);
        }
        for (AviDirectory directory : metadata.getDirectoriesOfType(AviDirectory.class)) {
            Double durationInMicroseconds = directory.getDoubleObject(AviDirectory.TAG_DURATION);
            if (durationInSeconds == null && durationInMicroseconds != null) durationInSeconds = durationInMicroseconds / 1_000_000;
        }
        if (durationInSeconds != null) addDuration(technicalProperties, durationInSeconds);

        Integer width = null;
        Integer height = null;
        for (Directory directory : metadata.getDirectories()) {
            if (width != null) break;
            int widthTag = directory instanceof Mp4VideoDirectory ? Mp4VideoDirectory.TAG_WIDTH : directory instanceof QuickTimeVideoDirectory ? QuickTimeVideoDirectory.TAG_WIDTH
                    : directory instanceof AviDirectory ? AviDirectory.TAG_WIDTH : tagNamed(directory, "Image Width");
            int heightTag = directory instanceof Mp4VideoDirectory ? Mp4VideoDirectory.TAG_HEIGHT : directory instanceof QuickTimeVideoDirectory ? QuickTimeVideoDirectory.TAG_HEIGHT
                    : directory instanceof AviDirectory ? AviDirectory.TAG_HEIGHT : tagNamed(directory, "Image Height");
            Integer candidateWidth = widthTag < 0 ? null : directory.getInteger(widthTag);
            Integer candidateHeight = heightTag < 0 ? null : directory.getInteger(heightTag);
            if (candidateWidth != null && candidateHeight != null && candidateWidth > 0 && candidateHeight > 0) {
                width = candidateWidth;
                height = candidateHeight;
            }
        }
        if (width != null) technicalProperties.add(new TechnicalPropertyDto("Resolution", width + " × " + height));
        return technicalProperties;
    }

    private static int tagNamed(Directory directory, String tagName) {
        return directory.getTags().stream().filter(tag -> tag.getTagName().equals(tagName)).mapToInt(tag -> tag.getTagType()).findFirst().orElse(-1);
    }

    private static void addDuration(List<TechnicalPropertyDto> technicalProperties, double durationInSeconds) {
        if (durationInSeconds <= 0) return;
        long seconds = Math.round(durationInSeconds);
        technicalProperties.add(new TechnicalPropertyDto("Duration", seconds >= 3600
                ? String.format(Locale.ROOT, "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60) : String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60)));
    }
}
