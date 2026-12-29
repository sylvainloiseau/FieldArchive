package fr.cnrs.lacito.fieldarchive.services.importer;

import fr.cnrs.lacito.fieldarchive.exception.BadRequestException;
import fr.cnrs.lacito.ricimporterplugin.ConverterOptions;
import fr.cnrs.lacito.ricimporterplugin.InputKind;
import fr.cnrs.lacito.ricimporterplugin.OptionDescriptor;
import fr.cnrs.lacito.ricimporterplugin.RdfConverterProvider;
import org.eclipse.rdf4j.rio.RDFHandler;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * An importer provided by a plugin: an {@link RdfConverterProvider} found in a jar of a
 * {@code ricImporterPlugins} directory. Its properties are read once, when the plugin is
 * loaded, so that a misbehaving provider fails at scan time rather than in the UI.
 */
public final class PluginImporter implements Importer {

    private final RdfConverterProvider provider;
    private final ClassLoader pluginClassLoader;
    private final String name;
    private final String description;
    private final List<OptionDescriptor> optionDescriptors;
    private final InputKind inputKind;
    private final ImporterOrigin origin;
    private final String version;
    private final Path pluginLocation;

    PluginImporter(RdfConverterProvider provider, ClassLoader pluginClassLoader, ImporterOrigin origin, String version,
                   Path pluginLocation) {
        this.provider = provider;
        this.pluginClassLoader = pluginClassLoader;
        this.name = provider.name();
        this.description = provider.description();
        this.optionDescriptors = List.copyOf(provider.options());
        this.inputKind = provider.inputKind() == null ? InputKind.FILE_OR_DIRECTORY : provider.inputKind();
        this.origin = origin;
        this.version = version;
        this.pluginLocation = pluginLocation;
    }

    @Override public String id() { return name; }
    @Override public String label() { return name; }
    @Override public String description() { return description; }
    @Override public List<OptionDescriptor> optionDescriptors() { return optionDescriptors; }
    @Override public InputKind inputKind() { return inputKind; }
    @Override public ImporterOrigin origin() { return origin; }
    @Override public String version() { return version; }
    @Override public Path pluginLocation() { return pluginLocation; }

    ClassLoader pluginClassLoader() {
        return pluginClassLoader;
    }

    @Override
    public void emit(ImportInput input, ImportSettings settings, RDFHandler handler) {
        Path path = input.path();
        if (path == null) {
            throw new BadRequestException("The " + name + " importer reads a path on this machine, not an uploaded file.");
        }
        if (!Files.exists(path)) {
            throw new BadRequestException("Not found: " + path);
        }
        boolean isDirectory = Files.isDirectory(path);
        if (isDirectory && !inputKind.acceptsDirectory()) {
            throw new BadRequestException("The " + name + " importer reads a file, not a directory: " + path);
        }
        if (!isDirectory && !inputKind.acceptsFile()) {
            throw new BadRequestException("The " + name + " importer reads a directory, not a file: " + path);
        }
        ConverterOptions.Builder converterOptions = ConverterOptions.builder(settings.baseIri()).setAll(settings.importerOptions());
        if (settings.definedFolderIri() != null) converterOptions.set(DEFINED_FOLDER_IRI_OPTION, settings.definedFolderIri());

        // The plugin may look things up through the context class loader (ServiceLoader, Rio…).
        Thread currentThread = Thread.currentThread();
        ClassLoader previousContextClassLoader = currentThread.getContextClassLoader();
        currentThread.setContextClassLoader(pluginClassLoader);
        try {
            provider.create(path, converterOptions.build()).convert(handler);
        } finally {
            currentThread.setContextClassLoader(previousContextClassLoader);
        }
    }
}
