package com.downloader.engine;

import com.downloader.util.FileNameUtils;
import javax.xml.stream.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;

/** Reads HTTP mirrors and SHA-256 hashes from Metalink 4 documents. */
public final class MetalinkReader {
    public record FileEntry(String name, long size, String sha256, List<String> urls) { }
    private record Url(String value, int priority) { }
    private MetalinkReader() { }

    public static List<FileEntry> read(Path path) throws IOException {
        if (Files.size(path) > 4 * 1024 * 1024) throw new IOException("Metalink files must be under 4 MiB.");
        try (InputStream input = Files.newInputStream(path)) {
            XMLInputFactory factory = XMLInputFactory.newFactory();
            factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
            factory.setProperty("javax.xml.stream.isSupportingExternalEntities", false);
            XMLStreamReader xml = factory.createXMLStreamReader(input);
            List<FileEntry> files = new ArrayList<>();
            String name = null, sha = null;
            long size = -1;
            List<Url> urls = new ArrayList<>();
            try {
                while (xml.hasNext()) {
                    int event = xml.next();
                    if (event == XMLStreamConstants.DTD) throw new IOException("Document types are not supported.");
                    if (event == XMLStreamConstants.START_ELEMENT) {
                        String tag = xml.getLocalName();
                        if (tag.equals("file")) {
                            if (name != null) throw new IOException("Nested files are not supported.");
                            name = FileNameUtils.sanitizeFileName(xml.getAttributeValue(null, "name"));
                            if (name.isBlank()) throw new IOException("A file name is required.");
                            sha = null; size = -1; urls = new ArrayList<>();
                        } else if (name != null && tag.equals("size")) {
                            try { size = Long.parseLong(xml.getElementText().trim()); }
                            catch (NumberFormatException ex) { throw new IOException("Invalid file size.", ex); }
                        } else if (name != null && tag.equals("hash")) {
                            String type = xml.getAttributeValue(null, "type");
                            String value = xml.getElementText().trim();
                            if ("sha-256".equalsIgnoreCase(type) || "sha256".equalsIgnoreCase(type)) {
                                if (!value.matches("(?i)[0-9a-f]{64}")) throw new IOException("Invalid SHA-256.");
                                sha = value.toLowerCase(Locale.ROOT);
                            }
                        } else if (name != null && tag.equals("url")) {
                            int priority = 999999;
                            try { priority = Integer.parseInt(xml.getAttributeValue(null, "priority")); }
                            catch (RuntimeException ignored) { }
                            String url = xml.getElementText().trim();
                            try {
                                HttpDownloadClient.validateAndParseUrl(url);
                                if (urls.size() < 32) urls.add(new Url(url, priority));
                            } catch (IllegalArgumentException ignored) { }
                        }
                    } else if (event == XMLStreamConstants.END_ELEMENT && xml.getLocalName().equals("file") && name != null) {
                        var ordered = urls.stream().sorted(Comparator.comparingInt(Url::priority)).map(Url::value).distinct().toList();
                        if (!ordered.isEmpty()) {
                            if (files.size() >= 100) throw new IOException("A Metalink can contain up to 100 files.");
                            files.add(new FileEntry(name, size, sha, ordered));
                        }
                        name = null;
                    }
                }
            } finally { xml.close(); }
            if (files.isEmpty()) throw new IOException("No HTTP file URLs found in the Metalink.");
            return List.copyOf(files);
        } catch (XMLStreamException ex) { throw new IOException("Invalid Metalink XML.", ex); }
    }
}
