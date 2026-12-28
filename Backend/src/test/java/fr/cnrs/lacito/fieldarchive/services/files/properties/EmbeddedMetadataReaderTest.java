package fr.cnrs.lacito.fieldarchive.services.files.properties;

import fr.cnrs.lacito.fieldarchive.dtos.files.FileDtos.TechnicalPropertyDto;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** The files are built here, so that no recording is stored in the repository. */
class EmbeddedMetadataReaderTest {

    @TempDir Path directory;
    private final EmbeddedMetadataReader reader = new EmbeddedMetadataReader();

    private static byte[] littleEndianChunk(String name, byte[] content) {
        ByteBuffer chunk = ByteBuffer.allocate(8 + content.length + (content.length & 1)).order(ByteOrder.LITTLE_ENDIAN);
        return chunk.put(name.getBytes(StandardCharsets.US_ASCII)).putInt(content.length).put(content).array();
    }

    private static byte[] join(byte[]... parts) throws IOException {
        ByteArrayOutputStream joined = new ByteArrayOutputStream();
        for (byte[] part : parts) joined.write(part);
        return joined.toByteArray();
    }

    private static byte[] text(String text) {
        return text.getBytes(StandardCharsets.US_ASCII);
    }

    /** 48 kHz, 24 bits, stereo, 2 seconds. */
    private Path writeWave(String name, byte[]... dateChunks) throws IOException {
        byte[] format = ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN).putShort((short) 1).putShort((short) 2).putInt(48_000).putInt(288_000)
                .putShort((short) 6).putShort((short) 24).array();
        byte[] content = join(text("WAVE"), littleEndianChunk("fmt ", format), join(dateChunks), littleEndianChunk("data", new byte[576_000]));
        return Files.write(directory.resolve(name), littleEndianChunk("RIFF", content));
    }

    private static byte[] broadcastChunk(String date) {
        ByteBuffer broadcast = ByteBuffer.allocate(602);
        broadcast.position(320);
        return littleEndianChunk("bext", broadcast.put(text(date)).array());
    }

    private static byte[] creationDateChunk(String date) throws IOException {
        return littleEndianChunk("LIST", join(text("INFO"), littleEndianChunk("ISFT", text("REC")), littleEndianChunk("ICRD", text(date))));
    }

    @Test
    void readsTheDateAndTheFormatOfAWaveFile() throws IOException {
        EmbeddedMetadataReader.EmbeddedMetadata metadata = reader.read(writeWave("a.wav", creationDateChunk("2015-05-05"), broadcastChunk("2013-11-09")));
        assertEquals(LocalDate.of(2013, 11, 9), metadata.date(), "the broadcast date is preferred");
        assertEquals("audio/wav", metadata.mimeType());
        assertEquals(List.of(new TechnicalPropertyDto("Duration", "0:02"), new TechnicalPropertyDto("Sampling", "48.0 kHz, 24 bits, stereo")), metadata.technicalProperties());
        assertEquals(LocalDate.of(2015, 5, 5), reader.read(writeWave("b.wav", creationDateChunk("2015-05-05"))).date());
        assertEquals(LocalDate.of(2015, 5, 5), reader.read(writeWave("c.wav", broadcastChunk("2015:05:05"))).date());
        assertNull(reader.read(writeWave("d.wav", broadcastChunk("1970-01-01"))).date());
    }

    private static byte[] box(String name, byte[] content) {
        return ByteBuffer.allocate(8 + content.length).putInt(8 + content.length).put(text(name)).put(content).array();
    }

    private Path writeMovie(String name, String brand, long secondsSince1904) throws IOException {
        ByteBuffer movieHeader = ByteBuffer.allocate(100).putInt(0).putInt((int) secondsSince1904).putInt((int) secondsSince1904).putInt(1_000).putInt(65_000).putInt(0x00010000).putShort((short) 0x0100);
        return Files.write(directory.resolve(name), join(box("ftyp", join(text(brand), new byte[4], text(brand))), box("moov", box("mvhd", movieHeader.array())), box("mdat", new byte[16])));
    }

    @Test
    void readsTheDateAndTheDurationOfAVideo() throws IOException {
        long secondsBetween1904And1970 = 2_082_844_800L;
        long shotAt = Instant.parse("2013-11-09T12:00:00Z").getEpochSecond() + secondsBetween1904And1970;
        for (Path movie : List.of(writeMovie("a.mp4", "isom", shotAt), writeMovie("a.mov", "qt  ", shotAt))) {
            EmbeddedMetadataReader.EmbeddedMetadata metadata = reader.read(movie);
            assertEquals(LocalDate.of(2013, 11, 9), metadata.date(), movie.toString());
            assertTrue(metadata.technicalProperties().contains(new TechnicalPropertyDto("Duration", "1:05")), metadata.technicalProperties().toString());
        }
        assertNull(reader.read(writeMovie("unset.mp4", "isom", 0)).date(), "1904 is the date of a clock never set");
    }

    @Test
    void readsTheResolutionOfAnImage() throws IOException {
        Path image = directory.resolve("a.png");
        javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(40, 30, java.awt.image.BufferedImage.TYPE_INT_RGB), "png", image.toFile());
        EmbeddedMetadataReader.EmbeddedMetadata metadata = reader.read(image);
        assertEquals("image/png", metadata.mimeType());
        assertEquals(List.of(new TechnicalPropertyDto("Resolution", "40 × 30")), metadata.technicalProperties());
    }

    @Test
    void aDamagedOrEmptyFileSaysNothing() throws IOException {
        for (String name : List.of("a.wav", "a.mp4", "a.jpg", "a.mov", "a.avi")) {
            Path damagedFile = Files.write(directory.resolve(name), text("RIFFxxxxWAVEfmt "));
            assertNull(reader.read(damagedFile).date(), name);
            Path emptyFile = Files.write(directory.resolve("empty-" + name), new byte[0]);
            assertNull(reader.read(emptyFile).date(), name);
            assertNotNull(reader.read(emptyFile).mimeType(), name);
        }
        assertEquals("application/xml", reader.read(Files.writeString(directory.resolve("S3.eaf"), "<x/>")).mimeType());
    }
}
