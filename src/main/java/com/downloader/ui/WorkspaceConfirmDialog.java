package com.downloader.ui;

import javax.swing.*;
import java.awt.Color;
import java.awt.Component;

/** Confirmation dialogs with explicitly painted workspace buttons. */
final class WorkspaceConfirmDialog {
    private WorkspaceConfirmDialog() {}
    record Confirmation(JOptionPane pane, JButton primary) {}

    static Confirmation message(Object message) {
        JButton ok = primaryButton("OK");
        JOptionPane pane = new JOptionPane(message, JOptionPane.PLAIN_MESSAGE, JOptionPane.DEFAULT_OPTION,
                null, new Object[]{ok}, ok);
        WorkspaceDialogTheme.style(pane);
        pane.setBackground(DesktopTheme.colors().surface());
        stylePrimary(ok);
        ok.addActionListener(e -> pane.setValue(JOptionPane.OK_OPTION));
        return new Confirmation(pane, ok);
    }

    static void showMessage(Component parent, Object message, String title) {
        display(parent, message(message), title);
    }

    private static JButton primaryButton(String text) {
        return new JButton(text);
    }

    private static void stylePrimary(JButton button) {
        WorkspaceDialogTheme.style(button);
        button.setBackground(new Color(64, 95, 209));
        button.setForeground(Color.WHITE);
        button.putClientProperty("workspace.outline", false);
        button.putClientProperty("workspace.primary", true);
        button.setOpaque(false);
        button.setContentAreaFilled(false);
        button.setBorderPainted(false);
        button.repaint();
    }

    private static void styleSecondary(JButton button) {
        WorkspaceControls.install(button);
        button.setBackground(DesktopTheme.colors().surface());
        button.setForeground(DesktopTheme.colors().text());
        button.putClientProperty("workspace.outline", true);
        button.putClientProperty("workspace.primary", false);
        button.setBorder(BorderFactory.createEmptyBorder(7, 12, 7, 12));
        button.repaint();
    }

    static Confirmation create(Object message, int optionType) {
        boolean yesNo = optionType == JOptionPane.YES_NO_OPTION;
        if (!yesNo && optionType != JOptionPane.OK_CANCEL_OPTION)
            throw new IllegalArgumentException("Unsupported confirmation options.");
        JButton primary = primaryButton(yesNo ? "Yes" : "OK");
        JButton secondary = new JButton(yesNo ? "No" : "Cancel");
        JOptionPane pane = new JOptionPane(message, JOptionPane.PLAIN_MESSAGE, JOptionPane.DEFAULT_OPTION,
                null, new Object[]{primary, secondary}, primary);
        WorkspaceDialogTheme.style(pane);
        pane.setBackground(DesktopTheme.colors().surface());
        stylePrimary(primary);
        WorkspaceDialogTheme.style(secondary);
        primary.addActionListener(e -> pane.setValue(JOptionPane.YES_OPTION));
        secondary.addActionListener(e -> pane.setValue(yesNo ? JOptionPane.NO_OPTION : JOptionPane.CANCEL_OPTION));
        return new Confirmation(pane, primary);
    }

    static int show(Component parent, Object message, String title, int optionType) {
        Confirmation confirmation = create(message, optionType);
        return display(parent, confirmation, title);
    }

    private static int display(Component parent, Confirmation confirmation, String title) {
        JDialog dialog = confirmation.pane().createDialog(parent, title);
        dialog.getContentPane().setBackground(DesktopTheme.colors().surface());
        WorkspaceDialogTheme.style(dialog.getContentPane());
        stylePrimary(confirmation.primary());
        styleSecondaryButtons(dialog.getContentPane(), confirmation.primary());
        dialog.getRootPane().setDefaultButton(confirmation.primary());
        dialog.setVisible(true);
        dialog.dispose();
        Object value = confirmation.pane().getValue();
        return value instanceof Integer result ? result : JOptionPane.CLOSED_OPTION;
    }

    private static void styleSecondaryButtons(Component component, JButton primary) {
        if (component instanceof JButton button && button != primary) {
            styleSecondary(button);
            return;
        }
        if (component instanceof java.awt.Container container)
            for (Component child : container.getComponents()) styleSecondaryButtons(child, primary);
    }
}
