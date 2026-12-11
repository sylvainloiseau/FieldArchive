package fr.cnrs.lacito.fieldarchive.services.importer;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.AppenderBase;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Collects the warnings logged during an import, so that they can be shown to the user: the
 * plugin API has no warning channel, and plugins (lameta2rico) log what they skip or guess with
 * SLF4J. Only the events of the importing thread, at WARN or above, and not from FieldArchive
 * itself, are kept.
 */
public final class ImportWarningCollector implements AutoCloseable {

    static final int MAX_WARNINGS = 200;
    private static final String OWN_PACKAGE = "fr.cnrs.lacito.fieldarchive";

    private final List<String> warnings = Collections.synchronizedList(new ArrayList<>());
    private int droppedWarningCount;
    private final Logger rootLogger;
    private final AppenderBase<ILoggingEvent> appender;

    private ImportWarningCollector(Logger rootLogger, String threadName) {
        this.rootLogger = rootLogger;
        if (rootLogger == null) {
            this.appender = null;
            return;
        }
        this.appender = new AppenderBase<>() {
            @Override
            protected void append(ILoggingEvent event) {
                if (!threadName.equals(event.getThreadName())) return;
                if (!event.getLevel().isGreaterOrEqual(Level.WARN)) return;
                if (event.getLoggerName().startsWith(OWN_PACKAGE)) return;
                synchronized (warnings) {
                    if (warnings.size() < MAX_WARNINGS) warnings.add(event.getFormattedMessage());
                    else droppedWarningCount++;
                }
            }
        };
        appender.setName("import-warnings-" + threadName);
        appender.setContext(rootLogger.getLoggerContext());
        appender.start();
        rootLogger.addAppender(appender);
    }

    /** Starts collecting on the current thread; a no-op when the logging backend is not Logback. */
    public static ImportWarningCollector start() {
        Logger rootLogger = LoggerFactory.getILoggerFactory() instanceof LoggerContext context
                ? context.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME)
                : null;
        return new ImportWarningCollector(rootLogger, Thread.currentThread().getName());
    }

    /** The warnings so far, plus a last line counting the ones not kept. */
    public List<String> warnings() {
        synchronized (warnings) {
            List<String> out = new ArrayList<>(warnings);
            if (droppedWarningCount > 0) out.add("… and " + droppedWarningCount + " more warning(s), see the application log.");
            return out;
        }
    }

    @Override
    public void close() {
        if (appender != null) {
            rootLogger.detachAppender(appender);
            appender.stop();
        }
    }
}
