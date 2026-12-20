package com.downloader.packaging;

import javax.swing.JOptionPane;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Starts the same uninstall command Windows registers for VeloFetch. */
public final class Uninstaller {
    private static final String[] UNINSTALL_ROOTS = {
            "HKEY_CURRENT_USER\\Software\\Microsoft\\Windows\\CurrentVersion\\Uninstall",
            "HKEY_LOCAL_MACHINE\\Software\\Microsoft\\Windows\\CurrentVersion\\Uninstall",
            "HKEY_LOCAL_MACHINE\\Software\\WOW6432Node\\Microsoft\\Windows\\CurrentVersion\\Uninstall"
    };
    private static final Pattern REGISTRY_KEY = Pattern.compile("(?m)^(HKEY_(?:CURRENT_USER|LOCAL_MACHINE)\\\\[^\\r\\n]+)$");
    private static final Pattern PRODUCT_CODE = Pattern.compile("\\{[0-9A-Fa-f]{8}-(?:[0-9A-Fa-f]{4}-){3}[0-9A-Fa-f]{12}}");

    private Uninstaller() { }

    public static void main(String[] args) {
        try {
            Installation installation = findInstallation();
            if (installation.productCode() != null) {
                new ProcessBuilder("msiexec.exe", "/x", installation.productCode(), "/passive").start();
            } else {
                startRegisteredCommand(installation.command());
            }
        } catch (Exception error) {
            JOptionPane.showMessageDialog(null,
                    "VeloFetch could not start its uninstaller. You can remove it from Windows Settings > Apps > Installed apps.\n\n"
                            + error.getMessage(),
                    "VeloFetch Uninstaller", JOptionPane.ERROR_MESSAGE);
        }
    }

    private static Installation findInstallation() throws IOException, InterruptedException {
        for (String root : UNINSTALL_ROOTS) {
            String keys;
            try { keys = run("reg.exe", "query", root, "/s", "/f", "VeloFetch", "/d"); }
            catch (IOException ignored) { continue; }
            Matcher matcher = REGISTRY_KEY.matcher(keys);
            while (matcher.find()) {
                String key = matcher.group(1);
                String details;
                try { details = run("reg.exe", "query", key); }
                catch (IOException ignored) { continue; }
                if (!details.matches("(?is).*DisplayName\\s+REG_SZ\\s+VeloFetch(?:\\s|$).*")
                        && !details.matches("(?is).*DisplayName\\s+REG_SZ\\s+VeloFetch$.*")) continue;
                String command = value(details, "QuietUninstallString");
                if (command == null) command = value(details, "UninstallString");
                if (command == null || command.isBlank()) continue;
                Matcher code = PRODUCT_CODE.matcher(command);
                return new Installation(code.find() ? code.group() : null, command.trim());
            }
        }
        throw new IOException("The VeloFetch uninstall command was not found in Windows.");
    }

    private static String value(String details, String name) {
        Matcher matcher = Pattern.compile("(?im)^\\s*" + Pattern.quote(name) + "\\s+REG_(?:SZ|EXPAND_SZ)\\s+(.+?)\\s*$").matcher(details);
        return matcher.find() ? matcher.group(1).trim() : null;
    }

    private static void startRegisteredCommand(String command) throws IOException {
        String executable;
        String arguments;
        if (command.startsWith("\"")) {
            int end = command.indexOf('"', 1);
            if (end < 0) throw new IOException("The registered uninstall command is malformed.");
            executable = command.substring(1, end);
            arguments = command.substring(end + 1).trim();
        } else {
            int end = command.indexOf(' ');
            executable = end < 0 ? command : command.substring(0, end);
            arguments = end < 0 ? "" : command.substring(end + 1).trim();
        }
        Matcher environment = Pattern.compile("%([^%]+)%").matcher(executable);
        StringBuilder expanded = new StringBuilder();
        while (environment.find()) {
            String value = System.getenv(environment.group(1));
            environment.appendReplacement(expanded, Matcher.quoteReplacement(value == null ? environment.group() : value));
        }
        environment.appendTail(expanded);
        executable = expanded.toString();
        java.util.List<String> invocation = new java.util.ArrayList<>();
        invocation.add(executable);
        if (!arguments.isBlank()) invocation.addAll(splitArguments(arguments));
        new ProcessBuilder(invocation).start();
    }

    private static java.util.List<String> splitArguments(String arguments) {
        java.util.List<String> result = new java.util.ArrayList<>();
        Matcher matcher = Pattern.compile("\"([^\"]*)\"|(\\S+)").matcher(arguments);
        while (matcher.find()) result.add(matcher.group(1) == null ? matcher.group(2) : matcher.group(1));
        return result;
    }

    private static String run(String... command) throws IOException, InterruptedException {
        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        byte[] output = process.getInputStream().readAllBytes();
        int status = process.waitFor();
        if (status != 0) throw new IOException(new String(output, StandardCharsets.UTF_8).trim());
        return new String(output, StandardCharsets.UTF_8);
    }

    private record Installation(String productCode, String command) { }
}
