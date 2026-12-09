package fr.cnrs.lacito.fieldarchive.dtos.matching;

/** Where a matching configuration comes from: the project file, the bundled default, or a parsed file (not saved). */
public enum ConfigurationOrigin {
    PROJECT, DEFAULT, IMPORT
}
