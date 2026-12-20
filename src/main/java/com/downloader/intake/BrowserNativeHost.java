package com.downloader.intake;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Map;

/** Chromium native messaging entry point. Standard output is reserved for framed replies. */
public final class BrowserNativeHost {
    private static final ObjectMapper JSON = new ObjectMapper();
    public static void main(String[] args) throws IOException {
        exchange(System.in, System.out);
    }
    static void exchange(InputStream input, OutputStream output) throws IOException {
        byte[] header = input.readNBytes(4);
        if (header.length != 4) return;
        int length = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN).getInt();
        Map<String, ?> reply;
        try {
            if (length < 1 || length > 131072) throw new IOException("Invalid message length");
            byte[] bytes = input.readNBytes(length);
            if (bytes.length != length) throw new IOException("Incomplete message");
            BrowserInbox.Link link = JSON.readValue(bytes, BrowserInbox.Link.class);
            BrowserInbox.submit(link.url());
            reply = Map.of("ok", true);
        } catch (Exception ex) { reply = Map.of("ok", false, "error", "Could not queue link."); }
        byte[] data = JSON.writeValueAsBytes(reply);
        output.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(data.length).array());
        output.write(data); output.flush();
    }
}
