package com.downloader.ui;

import java.awt.FileDialog;
import java.awt.Dialog;
import java.awt.Frame;
import java.awt.Window;
import java.io.File;
import java.io.FilenameFilter;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/** Uses Windows' Explorer-style file picker for file operations. */
final class WorkspaceFileDialogs {
    private WorkspaceFileDialogs() { }

    static Path openFile(Window parent, String title, String... extensions) {
        FileDialog dialog = create(parent, title, FileDialog.LOAD);
        dialog.setFilenameFilter(filter(extensions));
        return show(dialog);
    }

    static Path saveFile(Window parent, String title, String initialName, String... extensions) {
        FileDialog dialog = create(parent, title, FileDialog.SAVE);
        dialog.setFilenameFilter(filter(extensions));
        dialog.setFile(initialName);
        return show(dialog);
    }

    private static FileDialog create(Window parent, String title, int mode) {
        if (parent instanceof Dialog dialog) return new FileDialog(dialog, title, mode);
        if (parent instanceof Frame frame) return new FileDialog(frame, title, mode);
        return new FileDialog((Frame) null, title, mode);
    }

    private static FilenameFilter filter(String... extensions) {
        Set<String> accepted = Arrays.stream(extensions).map(value -> value.toLowerCase(Locale.ROOT))
                .collect(Collectors.toUnmodifiableSet());
        return (directory, name) -> {
            File file = new File(directory, name);
            if (file.isDirectory()) return true;
            String lower = name.toLowerCase(Locale.ROOT);
            return accepted.stream().anyMatch(extension -> lower.endsWith("." + extension));
        };
    }

    private static Path show(FileDialog dialog) {
        Window owner = dialog.getOwner();
        if (owner != null) dialog.setLocationRelativeTo(owner);
        dialog.setVisible(true);
        String selected = dialog.getFile();
        String directory = dialog.getDirectory();
        dialog.dispose();
        return selected == null || directory == null ? null : Path.of(directory, selected);
    }
}
