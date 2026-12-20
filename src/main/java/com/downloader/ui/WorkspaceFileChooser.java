package com.downloader.ui;

import javax.swing.JDialog;
import javax.swing.JFileChooser;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.HeadlessException;

/** File chooser with the workspace colors while retaining the platform file navigation UI. */
final class WorkspaceFileChooser extends JFileChooser {
    WorkspaceFileChooser() {
        super();
        configure();
    }

    WorkspaceFileChooser(String currentDirectory) {
        super(currentDirectory);
        configure();
    }

    private void configure() {
        setBackground(DesktopTheme.colors().surface());
        setForeground(DesktopTheme.colors().text());
        setPreferredSize(new Dimension(900, 560));
    }

    @Override
    protected JDialog createDialog(Component parent) throws HeadlessException {
        JDialog dialog = super.createDialog(parent);
        dialog.setBackground(DesktopTheme.colors().surface());
        WorkspaceDialogTheme.style(dialog.getContentPane());
        dialog.getContentPane().setBackground(DesktopTheme.colors().surface());
        return dialog;
    }
}
