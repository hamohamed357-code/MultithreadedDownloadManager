package com.downloader.util;

import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.logging.ConsoleHandler;
import java.util.logging.FileHandler;
import java.util.logging.Formatter;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

/**
 * Configures application-wide logging using java.util.logging with console and rotating file output.
 */
public final class AppLogger {

    private static final Logger ROOT_APP_LOGGER = Logger.getLogger("com.downloader");
    private static volatile boolean initialized = false;

    private AppLogger() {
    }

    public static synchronized void init() {
        if (initialized) {
            return;
        }
        ROOT_APP_LOGGER.setUseParentHandlers(false);
        ROOT_APP_LOGGER.setLevel(Level.INFO);

        for (Handler existing : ROOT_APP_LOGGER.getHandlers()) {
            ROOT_APP_LOGGER.removeHandler(existing);
        }

        Formatter formatter = new CompactFormatter();

        ConsoleHandler consoleHandler = new ConsoleHandler();
        consoleHandler.setLevel(Level.INFO);
        consoleHandler.setFormatter(formatter);
        ROOT_APP_LOGGER.addHandler(consoleHandler);

        try {
            Path logsDir = AppPaths.getLogsDirectory();
            Files.createDirectories(logsDir);
            String pattern = logsDir.resolve("downloader-%g.log").toString();
            FileHandler fileHandler = new FileHandler(pattern, 2 * 1024 * 1024, 3, true);
            fileHandler.setLevel(Level.ALL);
            fileHandler.setFormatter(formatter);
            ROOT_APP_LOGGER.addHandler(fileHandler);
        } catch (IOException e) {
            System.err.println("Warning: Could not initialize log file handler: " + e.getMessage());
        }

        initialized = true;
    }

    public static Logger getLogger(Class<?> clazz) {
        if (!initialized) {
            init();
        }
        return Logger.getLogger(clazz.getName());
    }

    private static final class CompactFormatter extends Formatter {
        private static final DateTimeFormatter TIME_FMT =
                DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS").withZone(ZoneId.systemDefault());

        @Override
        public String format(LogRecord record) {
            StringBuilder sb = new StringBuilder(128);
            sb.append(TIME_FMT.format(Instant.ofEpochMilli(record.getMillis())))
              .append(" [")
              .append(record.getLevel().getName())
              .append("] ")
              .append(record.getLoggerName())
              .append(" - ")
              .append(formatMessage(record))
              .append(System.lineSeparator());
            if (record.getThrown() != null) {
                StringWriter sw = new StringWriter();
                record.getThrown().printStackTrace(new PrintWriter(sw));
                sb.append(sw);
            }
            return sb.toString();
        }
    }
}
