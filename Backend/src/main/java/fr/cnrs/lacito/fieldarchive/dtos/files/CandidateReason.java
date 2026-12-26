package fr.cnrs.lacito.fieldarchive.dtos.files;

/** Why an entity is proposed for a file or folder (files-page.md §3.3 and §3.8), with its weight in the order of the list. */
public enum CandidateReason {
    /** Its identifier is the relative path, or one ends with the other. */
    SAME_PATH(100),
    /** One of its files has the same content. */
    SAME_CONTENT(97),
    /** It is stored in this folder, or in a folder above the file, without including the file. */
    SAME_LOCATION(95),
    /** The transcription names the recording that it describes. */
    NAMED_IN_FILE(92),
    TRANSCRIPTION_OF_SAME_BASE_NAME(90),
    /** It includes the part before, or after, this part of a split recording. */
    NEXT_PART(88),
    SAME_FILE_NAME(85),
    /** It describes a file with the same base name in the same folder. */
    SAME_BASE_NAME(75),
    /** It describes the folder, or other files of the folder. */
    SAME_FOLDER(55),
    ONLY_RECORDING_OF_FOLDER(50),
    /** Its date contains the estimated date of the file. */
    CLOSE_DATE(45),
    SIMILAR_NAME(30);

    public final int weight;

    CandidateReason(int weight) {
        this.weight = weight;
    }
}
