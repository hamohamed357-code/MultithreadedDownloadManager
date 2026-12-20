package com.downloader.ui;

import javax.swing.UIManager;
import java.awt.Color;
import java.awt.Font;

/** Shared colors for the desktop workspace and Swing dialogs. */
final class DesktopTheme {
    record Palette(Color canvas, Color surface, Color sidebar, Color text, Color muted,
                   Color border, Color selected, Color accent, Color track) { }

    static final Palette LIGHT = new Palette(color("f4f6fa"), color("ffffff"), color("eef1f7"),
            color("202c40"), color("64748b"), color("dce3ed"), color("e0e9ff"),
            color("405fd1"), color("e2e8f0"));
    static final Palette DARK = new Palette(color("171c28"), color("202737"), color("1b2230"),
            color("edf2fa"), color("a7b4c8"), color("364257"), color("30436c"),
            color("7895ff"), color("354158"));
    private static Palette current = LIGHT;

    private DesktopTheme() { }
    static Palette colors() { return current; }
    static boolean isDark() { return current == DARK; }
    private static Color color(String hex) { return new Color(Integer.parseInt(hex, 16)); }

    static void apply(boolean dark) {
        current = dark ? DARK : LIGHT;
        Palette p = current;
        Font font = new Font("Segoe UI", Font.PLAIN, 13);
        for (String key : new String[]{"Label.font", "Button.font", "TextField.font", "Table.font",
                "MenuItem.font", "CheckBox.font", "ComboBox.font", "OptionPane.font", "TabbedPane.font"}) {
            UIManager.put(key, font);
        }
        for (String key : new String[]{"Panel.background", "Dialog.background", "OptionPane.background", "TabbedPane.background",
                "Button.background", "CheckBox.background", "ComboBox.background", "TextField.background",
                "TextArea.background", "Table.background", "Viewport.background", "Menu.background",
                "MenuItem.background", "PopupMenu.background", "ScrollPane.background", "List.background",
                "TableHeader.background", "Spinner.background", "FormattedTextField.background", "TextPane.background",
                "EditorPane.background", "CheckBoxMenuItem.background", "RadioButtonMenuItem.background",
                "MenuBar.background", "ToolTip.background", "OptionPane.messageAreaBackground",
                "OptionPane.buttonAreaBackground", "FileChooser.background", "FileChooser.listViewBackground",
                "FileChooser.detailsViewBackground", "FileChooser.fileNameLabel.background",
                "FileChooser.filesOfTypeLabel.background", "FileChooser.listView.selectionBackground",
                "Tree.background", "Tree.textBackground", "Spinner.arrowButtonBackground"}) UIManager.put(key, p.surface());
        for (String key : new String[]{"Label.foreground", "Panel.foreground", "Button.foreground", "CheckBox.foreground",
                "ComboBox.foreground", "TextField.foreground", "TextArea.foreground", "Table.foreground",
                "Menu.foreground", "MenuItem.foreground", "OptionPane.messageForeground", "TableHeader.foreground",
                "Spinner.foreground", "FormattedTextField.foreground", "TextPane.foreground", "EditorPane.foreground",
                "CheckBoxMenuItem.foreground", "RadioButtonMenuItem.foreground", "TabbedPane.foreground",
                "MenuBar.foreground", "PopupMenu.foreground", "ToolTip.foreground", "OptionPane.buttonForeground",
                "FileChooser.foreground", "FileChooser.listViewForeground", "FileChooser.detailsViewForeground",
                "FileChooser.fileNameLabel.foreground", "FileChooser.filesOfTypeLabel.foreground",
                "FileChooser.lookInLabelForeground", "FileChooser.fileNameLabelForeground",
                "FileChooser.filesOfTypeLabelForeground", "Tree.foreground", "Tree.textForeground"}) UIManager.put(key, p.text());
        UIManager.put("TextField.caretForeground", p.text());
        UIManager.put("TextArea.caretForeground", p.text());
        UIManager.put("Table.selectionBackground", p.selected());
        UIManager.put("Table.selectionForeground", p.text());
        UIManager.put("ComboBox.selectionBackground", p.selected());
        UIManager.put("ComboBox.selectionForeground", p.text());
        UIManager.put("List.background", p.surface());
        UIManager.put("List.foreground", p.text());
        UIManager.put("List.selectionBackground", p.selected());
        UIManager.put("List.selectionForeground", p.text());
        UIManager.put("TextField.selectionBackground", p.selected());
        UIManager.put("TextArea.selectionBackground", p.selected());
        for (String prefix : new String[]{"TextField", "TextArea", "FormattedTextField", "TextPane", "EditorPane",
                "Menu", "MenuItem", "CheckBoxMenuItem", "RadioButtonMenuItem", "TabbedPane"}) {
            UIManager.put(prefix + ".selectionBackground", p.selected());
            UIManager.put(prefix + ".selectionForeground", p.text());
        }
        for (String prefix : new String[]{"TextField", "TextArea", "FormattedTextField", "TextPane", "EditorPane"}) {
            UIManager.put(prefix + ".caretForeground", p.text());
            UIManager.put(prefix + ".inactiveForeground", p.muted());
        }
        UIManager.put("ScrollBar.background", p.surface());
        UIManager.put("ScrollBar.thumb", p.border());
        UIManager.put("ScrollBar.track", p.sidebar());
        UIManager.put("Table.gridColor", p.border());
        UIManager.put("TabbedPane.selected", p.selected());
        UIManager.put("TabbedPane.contentAreaColor", p.surface());
        UIManager.put("TabbedPane.focus", p.accent());
        UIManager.put("MenuItem.disabledForeground", p.muted());
        UIManager.put("MenuItem.selectionBackground", p.selected());
        UIManager.put("MenuItem.selectionForeground", p.text());
        UIManager.put("CheckBoxMenuItem.selectionBackground", p.selected());
        UIManager.put("CheckBoxMenuItem.selectionForeground", p.text());
        UIManager.put("RadioButtonMenuItem.selectionBackground", p.selected());
        UIManager.put("RadioButtonMenuItem.selectionForeground", p.text());
        UIManager.put("Button.disabledText", p.muted());
        UIManager.put("ComboBox.disabledForeground", p.muted());
        UIManager.put("OptionPane.buttonFont", font);
        UIManager.put("OptionPane.messageFont", font);
        UIManager.put("MenuItem.acceleratorForeground", p.muted());
        UIManager.put("MenuItem.acceleratorSelectionForeground", p.text());
        UIManager.put("MenuUI", "javax.swing.plaf.basic.BasicMenuUI");
        UIManager.put("PopupMenuUI", "javax.swing.plaf.basic.BasicPopupMenuUI");
        UIManager.put("MenuItemUI", "javax.swing.plaf.basic.BasicMenuItemUI");
        UIManager.put("CheckBoxMenuItemUI", "javax.swing.plaf.basic.BasicCheckBoxMenuItemUI");
        UIManager.put("RadioButtonMenuItemUI", "javax.swing.plaf.basic.BasicRadioButtonMenuItemUI");
        UIManager.put("MenuItem.margin", new java.awt.Insets(6, 10, 6, 10));
        UIManager.put("Button.select", p.selected());
        UIManager.put("Button.focus", p.accent());
        UIManager.put("FileChooser.font", font);
        UIManager.put("FileChooser.listFont", font);
        UIManager.put("FileChooser.buttonFont", font);
        UIManager.put("FileChooser.listView.selectionForeground", p.text());
        UIManager.put("FileChooser.detailsView.selectionBackground", p.selected());
        UIManager.put("FileChooser.detailsView.selectionForeground", p.text());
        UIManager.put("Tree.selectionBackground", p.selected());
        UIManager.put("Tree.selectionForeground", p.text());
        UIManager.put("Tree.hash", p.border());
        UIManager.put("ToolTip.border", javax.swing.BorderFactory.createLineBorder(p.border()));
        UIManager.put("PopupMenu.border", javax.swing.BorderFactory.createLineBorder(p.border()));
    }
}
