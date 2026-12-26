package fr.cnrs.lacito.fieldarchive.services.files.properties;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

/**
 * The chunks of a WAV file that give its date and its format. Written here because the metadata library does not read
 * the broadcast chunk ({@code bext}, the date that field recorders write), and cuts the last character of the creation
 * date ({@code ICRD}) when it has no final zero.
 */
final class WaveFileReader {

    /** @param broadcastDate "2013-11-09", from {@code bext}; @param creationDate the text of {@code ICRD}; null when absent */
    record WaveFile(String broadcastDate, String creationDate, int sampleRate, int channelCount, int bitsPerSample, double durationInSeconds) {}

    private WaveFileReader() {}

    /** Null when the file is not a WAV file. */
    static WaveFile read(Path path) throws IOException {
        try (RandomAccessFile file = new RandomAccessFile(path.toFile(), "r")) {
            if (file.length() < 12) return null;
            String container = readFourCharacters(file);
            file.skipBytes(4);
            if (!container.matches("RIFF|RF64|BW64") || !readFourCharacters(file).equals("WAVE")) return null;

            String broadcastDate = null;
            String creationDate = null;
            int sampleRate = 0;
            int channelCount = 0;
            int bitsPerSample = 0;
            int bytesPerSecond = 0;
            long audioSize = 0;
            long audioSizeOfLongFile = 0;
            while (file.getFilePointer() + 8 <= file.length()) {
                String chunkName = readFourCharacters(file);
                long chunkSize = Integer.reverseBytes(file.readInt()) & 0xFFFFFFFFL;
                long chunkStart = file.getFilePointer();
                switch (chunkName) {
                    case "ds64" -> { // the sizes of a file over 4 GB
                        ByteBuffer sizes = readBuffer(file, 16);
                        audioSizeOfLongFile = sizes.getLong(8);
                    }
                    case "fmt " -> {
                        ByteBuffer format = readBuffer(file, 16);
                        channelCount = format.getShort(2);
                        sampleRate = format.getInt(4);
                        bytesPerSecond = format.getInt(8);
                        bitsPerSample = format.getShort(14);
                    }
                    case "bext" -> {
                        if (chunkSize >= 338) {
                            file.seek(chunkStart + 320); // after description (256), originator (32) and its reference (32)
                            broadcastDate = readText(file, 10);
                        }
                    }
                    case "LIST" -> {
                        if (readFourCharacters(file).equals("INFO")) creationDate = readCreationDate(file, Math.min(chunkStart + chunkSize, file.length()));
                    }
                    case "data" -> {
                        if (chunkSize == 0xFFFFFFFFL && audioSizeOfLongFile > 0) chunkSize = audioSizeOfLongFile;
                        audioSize = Math.min(chunkSize, file.length() - chunkStart);
                    }
                    default -> { }
                }
                long nextChunkStart = chunkStart + chunkSize + (chunkSize & 1);
                if (nextChunkStart <= chunkStart || nextChunkStart > file.length()) break;
                file.seek(nextChunkStart);
            }
            return new WaveFile(broadcastDate, creationDate, sampleRate, channelCount, bitsPerSample, bytesPerSecond > 0 ? (double) audioSize / bytesPerSecond : 0);
        }
    }

    private static String readCreationDate(RandomAccessFile file, long endOfList) throws IOException {
        while (file.getFilePointer() + 8 <= endOfList) {
            String fieldName = readFourCharacters(file);
            long fieldSize = Integer.reverseBytes(file.readInt()) & 0xFFFFFFFFL;
            long fieldStart = file.getFilePointer();
            if (fieldName.equals("ICRD")) return readText(file, (int) Math.min(fieldSize, 64));
            file.seek(Math.min(endOfList, fieldStart + fieldSize + (fieldSize & 1)));
        }
        return null;
    }

    private static String readFourCharacters(RandomAccessFile file) throws IOException {
        byte[] bytes = new byte[4];
        file.readFully(bytes);
        return new String(bytes, StandardCharsets.ISO_8859_1);
    }

    private static ByteBuffer readBuffer(RandomAccessFile file, int byteCount) throws IOException {
        byte[] bytes = new byte[byteCount];
        file.readFully(bytes);
        return ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
    }

    /** A text field, up to its first zero; null when blank. */
    private static String readText(RandomAccessFile file, int byteCount) throws IOException {
        byte[] bytes = new byte[(int) Math.min(byteCount, file.length() - file.getFilePointer())];
        file.readFully(bytes);
        String text = new String(bytes, StandardCharsets.ISO_8859_1);
        int zeroIndex = text.indexOf('\0');
        if (zeroIndex >= 0) text = text.substring(0, zeroIndex);
        return text.isBlank() ? null : text.trim();
    }
}
