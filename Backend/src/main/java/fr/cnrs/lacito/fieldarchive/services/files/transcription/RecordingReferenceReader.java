package fr.cnrs.lacito.fieldarchive.services.files.transcription;

import fr.cnrs.lacito.fieldarchive.services.files.FileNames;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The names of the recordings that a transcription file gives itself (files-page.md §3.8). Its paths often come from
 * another computer: only their file name is kept. XML is read without DTD nor external entity ({@code .trs} files declare
 * one, which must not be fetched).
 */
public final class RecordingReferenceReader {

    /** FLEx gives its media after the text: such a file is read to its end, but not a huge one. */
    private static final long MAXIMUM_FILE_SIZE = 50L * 1024 * 1024;
    private static final Pattern CHAT_MEDIA_LINE = Pattern.compile("^@Media:\\s*([^,]+?)\\s*(,.*)?$");
    private static final int MAXIMUM_CHAT_HEADER_LINE_COUNT = 200;

    private static final XMLInputFactory XML_INPUT_FACTORY = XMLInputFactory.newInstance();

    static {
        XML_INPUT_FACTORY.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        XML_INPUT_FACTORY.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        XML_INPUT_FACTORY.setXMLResolver((publicId, systemId, baseUri, namespace) -> InputStream.nullInputStream());
    }

    private RecordingReferenceReader() {}

    /** The file names, without their path, in the order of the file; empty when it gives none or is malformed. */
    public static List<String> recordingNamesIn(Path transcriptionFile) {
        try {
            if (Files.size(transcriptionFile) > MAXIMUM_FILE_SIZE) return List.of();
            List<String> references = switch (FileNames.extensionOf(transcriptionFile.getFileName().toString())) {
                case "eaf" -> referencesInAttributes(transcriptionFile, "MEDIA_DESCRIPTOR", List.of("RELATIVE_MEDIA_URL", "MEDIA_URL"), "TIME_ORDER");
                case "flextext" -> referencesInAttributes(transcriptionFile, "media", List.of("location"), null);
                case "trs" -> referencesInAttributes(transcriptionFile, "Trans", List.of("audio_filename"), "Episode");
                case "exb" -> referencesInAttributes(transcriptionFile, "referenced-file", List.of("url"), "basic-body");
                case "xml" -> referencesInAttributes(transcriptionFile, "SOUNDFILE", List.of("href"), null);
                case "cha" -> referencesInChatHeader(transcriptionFile);
                default -> List.of();
            };
            return references.stream().map(RecordingReferenceReader::fileNameOf).filter(fileName -> !fileName.isBlank()).distinct().toList();
        } catch (IOException | RuntimeException unreadableFile) {
            return List.of();
        }
    }

    /** The first non-empty attribute of each element of a name, up to an element that comes after them all. */
    private static List<String> referencesInAttributes(Path file, String elementName, List<String> attributeNames, String elementAfter) throws IOException {
        List<String> references = new ArrayList<>();
        try (InputStream content = Files.newInputStream(file)) {
            XMLStreamReader xmlReader = XML_INPUT_FACTORY.createXMLStreamReader(content);
            try {
                while (xmlReader.hasNext()) {
                    if (xmlReader.next() != XMLStreamConstants.START_ELEMENT) continue;
                    if (xmlReader.getLocalName().equals(elementAfter)) break;
                    if (!xmlReader.getLocalName().equals(elementName)) continue;
                    for (String attributeName : attributeNames) {
                        String reference = xmlReader.getAttributeValue(null, attributeName);
                        if (reference != null && !reference.isBlank()) {
                            references.add(reference);
                            break;
                        }
                    }
                }
            } finally {
                xmlReader.close();
            }
        } catch (XMLStreamException malformedFile) {
            return references; // what was read before the error
        }
        return references;
    }

    private static List<String> referencesInChatHeader(Path file) throws IOException {
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(Files.newInputStream(file), StandardCharsets.UTF_8))) {
            String line;
            for (int lineCount = 0; lineCount < MAXIMUM_CHAT_HEADER_LINE_COUNT && (line = reader.readLine()) != null; lineCount++) {
                Matcher mediaLine = CHAT_MEDIA_LINE.matcher(line);
                if (mediaLine.matches()) return List.of(mediaLine.group(1));
                if (line.startsWith("*")) break; // the first utterance: the header is over
            }
        }
        return List.of();
    }

    /** {@code file:///D:/Corpus/S%203.wav} → {@code S 3.wav}. */
    static String fileNameOf(String reference) {
        String path = reference.trim();
        if (path.startsWith("file:") || path.contains("%20")) {
            try {
                path = URLDecoder.decode(path.replace("+", "%2B"), StandardCharsets.UTF_8);
            } catch (IllegalArgumentException notEncoded) {
                // the name has a real "%"
            }
        }
        path = path.replace('\\', '/');
        return path.substring(path.lastIndexOf('/') + 1);
    }
}
