package dev.rodin.mt;

import android.content.Context;
import android.util.AtomicFile;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.Comparator;

/** Worker-only. Originals and article identifiers are hashed, never stored in filenames as text. */
final class ParagraphCache {
    private static final int CAPACITY = 512;
    private final File directory;

    ParagraphCache(Context context) {
        directory = new File(context.getCacheDir(), "paragraphs");
    }

    File entry(String article, Language from, Language to, Translator.Form form, String source) {
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            for (String field : new String[]{"v1", Model.SHA256, from.code, to.code, form.code, article, source}) {
                byte[] bytes = field.getBytes(StandardCharsets.UTF_8);
                digest.update(java.nio.ByteBuffer.allocate(4).putInt(bytes.length).array());
                digest.update(bytes);
            }
            return new File(directory, android.util.Base64.encodeToString(digest.digest(), android.util.Base64.URL_SAFE | android.util.Base64.NO_WRAP));
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }

    String read(File entry) {
        if (!entry.isFile()) return null;
        try {
            String text = new String(new AtomicFile(entry).readFully(), StandardCharsets.UTF_8);
            entry.setLastModified(System.currentTimeMillis());
            return text.isBlank() ? null : text;
        } catch (IOException ignored) {
            return null;
        }
    }

    void write(File entry, String text) {
        var file = new AtomicFile(entry);
        try {
            var stream = file.startWrite();
            try {
                stream.write(text.getBytes(StandardCharsets.UTF_8));
                file.finishWrite(stream);
            } catch (IOException e) {
                file.failWrite(stream);
                return;
            }
            File[] files = directory.listFiles();
            if (files != null && files.length > CAPACITY) {
                Arrays.sort(files, Comparator.comparingLong(File::lastModified));
                for (int i = 0; i < files.length - CAPACITY; i++) files[i].delete();
            }
        } catch (IOException ignored) {
            // A full cache must never prevent showing an already translated paragraph.
        }
    }
}
