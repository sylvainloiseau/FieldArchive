package fr.cnrs.lacito.fieldarchive.services.importer;

import fr.cnrs.lacito.ricimporterplugin.RdfConverterProvider;

import java.io.IOException;
import java.io.InputStream;
import java.net.MalformedURLException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.ServiceConfigurationError;
import java.util.ServiceLoader;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.stream.Stream;

/**
 * Finds the importer plugins of the {@code ricImporterPlugins} directories (no Spring).
 *
 * <p>In a directory, every {@code *.jar} is one plugin, and every subdirectory is one plugin made
 * of all the jars it contains (for plugins bringing their own libraries). Each plugin gets its own
 * {@link URLClassLoader} whose parent is the backend's class loader: RDF4J, SLF4J and the plugin
 * API come from the backend, so {@link RdfConverterProvider} is the same class on both sides.
 *
 * <p>A plugin that cannot be loaded is reported as a {@link PluginProblem}; it never stops the
 * scan. Names are compared ignoring case: two plugins of the same name in one directory are both
 * refused; between directories, the later one (the user's) replaces the earlier (the bundled).
 */
public final class ImporterPluginScanner {

    /** A directory to scan and the origin of the plugins found in it. */
    public record PluginDirectory(Path path, ImporterOrigin origin) {
    }

    /** The plugins found, the problems met, and the class loaders to close when discarded. */
    public record PluginScanResult(List<PluginImporter> plugins, List<PluginProblem> pluginProblems,
                             List<URLClassLoader> pluginClassLoaders) {
    }

    /** Upper bound on the providers read from one plugin (guards a misbehaving service file). */
    private static final int MAX_PROVIDERS_PER_PLUGIN = 50;

    private final ClassLoader parentClassLoader;

    public ImporterPluginScanner(ClassLoader parentClassLoader) {
        this.parentClassLoader = parentClassLoader;
    }

    /** Scans the directories in order; later directories take precedence over earlier ones. */
    public PluginScanResult scan(List<PluginDirectory> directories) {
        Map<String, PluginImporter> pluginByNameKey = new LinkedHashMap<>();
        List<PluginProblem> pluginProblems = new ArrayList<>();
        List<URLClassLoader> pluginClassLoaders = new ArrayList<>();

        for (PluginDirectory directory : directories) {
            if (directory.path() == null || !Files.isDirectory(directory.path())) continue;

            // Plugins of this directory, by lower-case name; null marks a duplicated name.
            Map<String, List<PluginImporter>> pluginsByNameKey = new LinkedHashMap<>();
            for (Path pluginUnit : pluginUnitsOf(directory.path(), pluginProblems)) {
                for (PluginImporter plugin : loadPluginUnit(pluginUnit, directory.origin(), pluginProblems, pluginClassLoaders)) {
                    pluginsByNameKey.computeIfAbsent(nameKey(plugin.id()), k -> new ArrayList<>()).add(plugin);
                }
            }
            for (List<PluginImporter> pluginsWithSameName : pluginsByNameKey.values()) {
                if (pluginsWithSameName.size() > 1) {
                    for (PluginImporter pluginWithSameName : pluginsWithSameName) {
                        pluginProblems.add(new PluginProblem(pluginWithSameName.pluginLocation().toString(), "Several plugins of "
                                + directory.path() + " are named \"" + pluginWithSameName.id() + "\"; none of them is used.", true));
                    }
                    continue;
                }
                PluginImporter plugin = pluginsWithSameName.get(0);
                PluginImporter replacedPlugin = pluginByNameKey.put(nameKey(plugin.id()), plugin);
                if (replacedPlugin != null) {
                    pluginProblems.add(new PluginProblem(replacedPlugin.pluginLocation().toString(), "The \"" + plugin.id()
                            + "\" plugin of " + plugin.pluginLocation() + " is used instead of this one.", false));
                }
            }
        }
        return new PluginScanResult(List.copyOf(pluginByNameKey.values()), List.copyOf(pluginProblems), List.copyOf(pluginClassLoaders));
    }

    static String nameKey(String name) {
        return name.toLowerCase(Locale.ROOT);
    }

    /** The plugins of a directory: its jars, and its subdirectories. Hidden entries are skipped. */
    private static List<Path> pluginUnitsOf(Path pluginDirectory, List<PluginProblem> pluginProblems) {
        try (Stream<Path> entries = Files.list(pluginDirectory)) {
            return entries
                    .filter(entry -> !entry.getFileName().toString().startsWith("."))
                    .filter(entry -> Files.isDirectory(entry) || isJar(entry))
                    .sorted()
                    .toList();
        } catch (IOException e) {
            pluginProblems.add(new PluginProblem(pluginDirectory.toString(), "Unreadable directory: " + e.getMessage(), true));
            return List.of();
        }
    }

    private static boolean isJar(Path path) {
        return Files.isRegularFile(path) && path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".jar");
    }

    private List<PluginImporter> loadPluginUnit(Path pluginUnit, ImporterOrigin origin, List<PluginProblem> pluginProblems,
                                      List<URLClassLoader> pluginClassLoaders) {
        List<Path> jarPaths;
        try {
            jarPaths = Files.isDirectory(pluginUnit) ? pluginUnitsOf(pluginUnit, pluginProblems).stream().filter(ImporterPluginScanner::isJar).toList()
                    : List.of(pluginUnit);
        } catch (RuntimeException e) {
            pluginProblems.add(new PluginProblem(pluginUnit.toString(), "Unreadable plugin: " + e.getMessage(), true));
            return List.of();
        }
        if (jarPaths.isEmpty()) {
            pluginProblems.add(new PluginProblem(pluginUnit.toString(), "No jar in this plugin directory.", true));
            return List.of();
        }
        for (Path jarPath : jarPaths) {
            try (JarFile ignored = new JarFile(jarPath.toFile())) {
                // readable
            } catch (IOException e) {
                pluginProblems.add(new PluginProblem(pluginUnit.toString(), "Not a valid jar file: " + jarPath.getFileName(), true));
                return List.of();
            }
        }

        URLClassLoader pluginClassLoader;
        try {
            URL[] jarUrls = new URL[jarPaths.size()];
            for (int i = 0; i < jarUrls.length; i++) jarUrls[i] = jarPaths.get(i).toUri().toURL();
            pluginClassLoader = new URLClassLoader("importer-plugin:" + pluginUnit.getFileName(), jarUrls, parentClassLoader);
        } catch (MalformedURLException e) {
            pluginProblems.add(new PluginProblem(pluginUnit.toString(), "Invalid path: " + e.getMessage(), true));
            return List.of();
        }

        String pluginVersionOf = pluginVersionOf(jarPaths);
        List<PluginImporter> plugins = new ArrayList<>();
        try {
            Iterator<RdfConverterProvider> providerIterator = ServiceLoader.load(RdfConverterProvider.class, pluginClassLoader).iterator();
            for (int i = 0; i < MAX_PROVIDERS_PER_PLUGIN; i++) {
                RdfConverterProvider provider;
                try {
                    if (!providerIterator.hasNext()) break;
                    provider = providerIterator.next();
                } catch (ServiceConfigurationError | LinkageError e) {
                    pluginProblems.add(new PluginProblem(pluginUnit.toString(), "Cannot load an importer: " + describeThrowable(e), true));
                    continue;
                }
                // ServiceLoader also sees the providers of the parent class loader: keep this plugin's own.
                if (provider.getClass().getClassLoader() != pluginClassLoader) continue;
                try {
                    PluginImporter plugin = new PluginImporter(provider, pluginClassLoader, origin, pluginVersionOf, pluginUnit);
                    if (plugin.id() == null || plugin.id().isBlank()) {
                        pluginProblems.add(new PluginProblem(pluginUnit.toString(), provider.getClass().getName()
                                + " has no name.", true));
                    } else if (nameKey(plugin.id()).equals(RdfFileImporter.ID)) {
                        pluginProblems.add(new PluginProblem(pluginUnit.toString(), "\"" + RdfFileImporter.ID
                                + "\" is reserved; the plugin cannot use this name.", true));
                    } else {
                        plugins.add(plugin);
                    }
                } catch (RuntimeException | LinkageError e) {
                    pluginProblems.add(new PluginProblem(pluginUnit.toString(), provider.getClass().getName()
                            + " cannot be used: " + describeThrowable(e), true));
                }
            }
        } catch (RuntimeException | LinkageError e) {
            pluginProblems.add(new PluginProblem(pluginUnit.toString(), "Cannot read the plugin: " + describeThrowable(e), true));
        }

        if (plugins.isEmpty()) {
            if (pluginProblems.stream().noneMatch(pluginProblem -> pluginProblem.pluginLocation().equals(pluginUnit.toString()))) {
                pluginProblems.add(new PluginProblem(pluginUnit.toString(), "No importer (" + RdfConverterProvider.class.getName()
                        + " service) in this plugin.", true));
            }
            closeQuietly(pluginClassLoader);
        } else {
            pluginClassLoaders.add(pluginClassLoader);
        }
        return plugins;
    }

    static String describeThrowable(Throwable throwable) {
        String message = throwable.getMessage();
        return throwable.getClass().getSimpleName() + (message == null ? "" : ": " + message);
    }

    /** The version in the first jar's Maven {@code pom.properties}, else its {@code Implementation-Version}. */
    static String pluginVersionOf(List<Path> jarPaths) {
        Path jarPath = jarPaths.get(0);
        try (JarFile jarFile = new JarFile(jarPath.toFile())) {
            var entries = jarFile.entries();
            while (entries.hasMoreElements()) {
                JarEntry entry = entries.nextElement();
                String name = entry.getName();
                if (name.startsWith("META-INF/maven/") && name.endsWith("/pom.properties")) {
                    Properties pomProperties = new Properties();
                    try (InputStream pomPropertiesStream = jarFile.getInputStream(entry)) {
                        pomProperties.load(pomPropertiesStream);
                    }
                    if (pomProperties.getProperty("version") != null) return pomProperties.getProperty("version");
                }
            }
            return jarFile.getManifest() == null ? null
                    : jarFile.getManifest().getMainAttributes().getValue("Implementation-Version");
        } catch (IOException e) {
            return null;
        }
    }

    static void closeQuietly(URLClassLoader pluginClassLoader) {
        try {
            pluginClassLoader.close();
        } catch (IOException ignored) {
            // best effort
        }
    }
}
