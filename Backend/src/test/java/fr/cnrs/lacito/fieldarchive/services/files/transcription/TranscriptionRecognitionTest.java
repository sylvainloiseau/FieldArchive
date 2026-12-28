package fr.cnrs.lacito.fieldarchive.services.files.transcription;

import fr.cnrs.lacito.fieldarchive.dtos.files.CandidateReason;
import fr.cnrs.lacito.fieldarchive.services.files.transcription.RecordingFinder.FoundRecordings;
import fr.cnrs.lacito.fieldarchive.services.files.transcription.TranscriptionFileRecognizer.TranscriptionCertainty;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static fr.cnrs.lacito.fieldarchive.services.files.transcription.TranscriptionFileRecognizer.TranscriptionCertainty.*;
import static org.junit.jupiter.api.Assertions.*;

/** The two questions of files-page.md §3.8, with one short file per format, in the form that its tool writes. */
class TranscriptionRecognitionTest {

    @TempDir
    Path directory;

    private final TranscriptionFileRecognizer recognizer = new TranscriptionFileRecognizer(TranscriptionVocabulary.KNOWN);

    private Path write(String fileName, String content) throws IOException {
        return write(fileName, content, StandardCharsets.UTF_8);
    }

    private Path write(String fileName, String content, Charset charset) throws IOException {
        return Files.write(directory.resolve(fileName), content.getBytes(charset));
    }

    private TranscriptionCertainty certaintyOf(String fileName, String content) throws IOException {
        return recognizer.recognize(fileName, write(fileName, content));
    }

    // ---- question 1: is it a transcription? ----

    @Test
    void theExtensionsOfTranscriptionToolsWhateverTheirCase() {
        for (String fileName : List.of("S3.eaf", "S3.TextGrid", "S3.flextext", "S3.trs", "S3.cha", "S3.exb", "S3.exs", "S3.EAF")) assertEquals(CERTAIN, recognizer.recognizeByName(fileName), fileName);
        for (String fileName : List.of("S3.srt", "S3.fr.srt", "S3.vtt", "S3.ttml")) assertEquals(PROBABLE, recognizer.recognizeByName(fileName), fileName);
    }

    @Test
    void companionFilesDictionariesAndRecordingsAreNotTranscriptions() {
        for (String fileName : List.of("S3.pfsx", "S3.etf", "S3.eaf.001", "S3.EAF.012", "~$S3_transcription.docx", "S3.bak", "lexicon.lift", "base.fwdata", "S3.wav", "notes.txt",
                "transcr.wav")) assertNull(recognizer.recognizeByName(fileName), fileName);
    }

    @Test
    void aWordInTheNameOfADocument() {
        for (String fileName : List.of("S3_Transcription.txt", "S3 transcripción.docx", "Transcrição-S3.odt", "S3_transcr_v2.docx", "trascrizione S3.pdf", "S3_Transkript.xlsx")) {
            assertEquals(POSSIBLE, recognizer.recognizeByName(fileName), fileName);
        }
        assertNull(recognizer.recognizeByName("prescription.docx"));
    }

    @Test
    void aSharedExtensionIsRecognisedByTheContent() throws IOException {
        assertEquals(CERTAIN, certaintyOf("pangloss.xml", "<?xml version=\"1.0\"?>\n<!DOCTYPE TEXT SYSTEM \"Archive.dtd\">\n<TEXT id=\"t1\" xml:lang=\"mvo\">\n<HEADER><SOUNDFILE href=\"S3.wav\"/></HEADER>\n<S id=\"s1\"><AUDIO start=\"0\" end=\"2.5\"/><FORM>a</FORM></S></TEXT>"));
        assertEquals(CERTAIN, certaintyOf("tei.xml", "<TEI xmlns=\"http://www.tei-c.org/ns/1.0\"><teiHeader><recordingStmt/></teiHeader></TEI>"));
        assertNull(certaintyOf("book.xml", "<TEI xmlns=\"http://www.tei-c.org/ns/1.0\"><text><p>A book</p></text></TEI>"));
        assertNull(certaintyOf("settings.xml", "<settings><user/></settings>"));
        assertEquals(CERTAIN, certaintyOf("toolbox.txt", "\\_sh v3.0  400  Text\n\\_DateStampHasFourDigitYear\n\n\\id S3\n\\ref S3.001\n\\tx mi kaikai\n"));
        assertNull(certaintyOf("lexicon.txt", "\\_sh v3.0  400  MDF 4.0\n\n\\lx kaikai\n\\ge eat\n"), "a dictionary");
        assertNull(certaintyOf("ideas.txt", "Some ideas about the texts"));
        assertEquals(CERTAIN, certaintyOf("whisper.json", "{\"text\": \"a b\", \"segments\": [{\"id\": 0, \"start\": 0.0, \"end\": 2.4, \"text\": \"a b\"}]}"));
        assertNull(certaintyOf("package.json", "{\"name\": \"app\", \"start\": \"now\"}"));
        assertEquals(CERTAIN, certaintyOf("whisper.tsv", "start\tend\ttext\n0\t2400\ta b\n"));
        assertNull(certaintyOf("table.tsv", "name\tage\nA\t3\n"));
    }

    // ---- question 2: the recording that the file names ----

    @Test
    void elanNamesItsMediaEvenFromAnotherComputer() throws IOException {
        assertEquals(List.of("S 3.wav", "S3.mp4"), RecordingReferenceReader.recordingNamesIn(write("S3.eaf", """
                <?xml version="1.0" encoding="UTF-8"?>
                <ANNOTATION_DOCUMENT FORMAT="3.0">
                  <HEADER MEDIA_FILE="" TIME_UNITS="milliseconds">
                    <MEDIA_DESCRIPTOR MEDIA_URL="file:///D:/Corpus/S%203.wav" MIME_TYPE="audio/x-wav"/>
                    <MEDIA_DESCRIPTOR MEDIA_URL="file:///C:/x/old.mp4" MIME_TYPE="video/mp4" RELATIVE_MEDIA_URL="./S3.mp4"/>
                  </HEADER>
                  <TIME_ORDER/>
                </ANNOTATION_DOCUMENT>""")));
    }

    @Test
    void theOtherFormatsThatNameTheirRecording() throws IOException {
        assertEquals(List.of("S3.wav"), RecordingReferenceReader.recordingNamesIn(write("a.flextext", """
                <document version="2"><interlinear-text><item type="title">S3</item><paragraphs/><media-files offset-type="milliseconds"><media guid="x" location="C:\\Users\\me\\S3.wav"/></media-files></interlinear-text></document>""")));
        assertEquals(List.of(), RecordingReferenceReader.recordingNamesIn(write("b.flextext", "<document><media location=\"\"/></document>")));
        assertEquals(List.of("S3"), RecordingReferenceReader.recordingNamesIn(write("c.trs", """
                <?xml version="1.0" encoding="UTF-8"?>
                <!DOCTYPE Trans SYSTEM "trans-14.dtd">
                <Trans scribe="me" audio_filename="S3" version="1"><Episode/></Trans>""")), "its DTD is not fetched");
        assertEquals(List.of("S3"), RecordingReferenceReader.recordingNamesIn(write("d.cha", "@UTF8\n@Begin\n@Languages:\teng\n@Media:\tS3, audio\n*CHI:\thello .\n@End\n")));
        assertEquals(List.of("S3.wav"), RecordingReferenceReader.recordingNamesIn(write("e.exb", "<basic-transcription><head><meta-information><referenced-file url=\"../audio/S3.wav\"/></meta-information></head><basic-body/></basic-transcription>")));
        assertEquals(List.of("S3.wav"), RecordingReferenceReader.recordingNamesIn(write("f.xml", "<TEXT><HEADER><SOUNDFILE href=\"S3.wav\"/></HEADER></TEXT>")));
        assertEquals(List.of(), RecordingReferenceReader.recordingNamesIn(write("g.TextGrid", "File type = \"ooTextFile\"", StandardCharsets.UTF_16)));
    }

    @Test
    void aMalformedFileKeepsTheAnswerOfItsName() throws IOException {
        Path malformedFile = write("S3.eaf", "<ANNOTATION_DOCUMENT><HEADER><MEDIA_DESCRIPTOR");
        assertEquals(CERTAIN, recognizer.recognize("S3.eaf", malformedFile));
        assertEquals(List.of(), RecordingReferenceReader.recordingNamesIn(malformedFile));
        assertEquals(List.of(), RecordingReferenceReader.recordingNamesIn(write("empty.eaf", "")));
        assertEquals(List.of(), RecordingReferenceReader.recordingNamesIn(directory.resolve("absent.eaf")));
    }

    @Test
    void anExternalEntityIsNotRead() throws IOException {
        Path secret = write("secret.txt", "secret");
        Path file = write("S3.eaf", "<?xml version=\"1.0\"?><!DOCTYPE x [<!ENTITY s SYSTEM \"" + secret.toUri() + "\">]><x><MEDIA_DESCRIPTOR MEDIA_URL=\"a.wav\"/>&s;</x>");
        assertTrue(RecordingReferenceReader.recordingNamesIn(file).stream().noneMatch(name -> name.contains("secret")));
    }

    // ---- question 2: the recording found among the files ----

    private static FoundRecordings found(List<String> filePaths, String transcriptionPath, String... recordingNames) {
        return new RecordingFinder(TranscriptionVocabulary.KNOWN, filePaths).findRecordingsOf(transcriptionPath, List.of(recordingNames));
    }

    private static void assertFound(CandidateReason reason, List<String> recordingPaths, FoundRecordings foundRecordings) {
        assertNotNull(foundRecordings);
        assertEquals(recordingPaths, foundRecordings.recordingRelativePaths());
        assertEquals(reason, foundRecordings.reason());
    }

    @Test
    void theRecordingThatTheFileNamesFirstInItsFolder() {
        List<String> filePaths = List.of("a/S3.WAV", "b/S3.wav", "b/other.eaf", "c/x.eaf");
        assertFound(CandidateReason.NAMED_IN_FILE, List.of("b/S3.wav"), found(filePaths, "b/other.eaf", "S3.wav"));
        assertFound(CandidateReason.NAMED_IN_FILE, List.of("a/S3.WAV"), found(List.of("a/S3.WAV", "c/x.eaf"), "c/x.eaf", "s3"));
    }

    @Test
    void theSameBaseNameWithoutItsKnownEndings() {
        List<String> recordings = List.of("S/S3.wav", "S/S4.wav");
        for (String fileName : List.of("S3.eaf", "S3.wav.annotations.eaf", "S3_Transcription.txt", "S3.fr.srt", "S3_fra.eaf", "S3_transcr_v2.docx", "S3 transcripción.docx", "S3_2026-03-12.eaf")) {
            FoundRecordings foundRecordings = found(recordings, "S/" + fileName);
            assertNotNull(foundRecordings, fileName);
            assertEquals(List.of("S/S3.wav"), foundRecordings.recordingRelativePaths(), fileName);
            assertEquals(CandidateReason.TRANSCRIPTION_OF_SAME_BASE_NAME, foundRecordings.reason(), fileName);
        }
        assertFound(CandidateReason.TRANSCRIPTION_OF_SAME_BASE_NAME, List.of("audio/S3.wav"), found(List.of("audio/S3.wav", "audio/S4.wav"), "transcriptions/S3.eaf"));
        assertNull(found(recordings, "S/S5.eaf"));
    }

    @Test
    void theOnlyRecordingOfTheFolder() {
        assertFound(CandidateReason.ONLY_RECORDING_OF_FOLDER, List.of("S/131109.wav"), found(List.of("S/131109.wav", "S/notes.txt", "T/x.wav"), "S/story.eaf"));
        assertNull(found(List.of("S/1.wav", "S/2.wav"), "S/story.eaf"));
        assertNull(found(List.of("T/1.wav"), "S/story.eaf"));
    }
}
