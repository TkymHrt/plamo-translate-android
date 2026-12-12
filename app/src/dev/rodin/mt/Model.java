package dev.rodin.mt;

import android.content.Context;
import android.net.Uri;
import android.os.StatFs;
import android.system.ErrnoException;
import android.system.Os;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.IntConsumer;

/** The only accepted checkpoint; the private filename is stable across app upgrades. */
public final class Model {
    public static final String DOWNLOAD_NAME = "plamo-3-translate-0.8b-Q4_K_M.gguf";
    static final String DOWNLOAD_PAGE = "https://huggingface.co/pfnet/plamo-3-translate-0.8b-GGUF/blob/"
            + "437115d67f543bcf630eac1cdc0735f8cdee4b2e/" + DOWNLOAD_NAME;
    private static final String FILENAME = "plamo.gguf";
    private static final long SIZE = 573126848L;
    static final String SHA256 = "70891ec70dc7ab4205745a38307867c2881b99239f20327927633abfe4bc9ec6";
    private Model() {}

    public static File file(Context context) { return new File(context.getFilesDir(), FILENAME); }
    public static boolean ready(Context context) {
        File file = file(context);
        return file.isFile() && file.length() == SIZE;
    }

    static final class InstallIssue extends IOException {
        InstallIssue(String message) { super(message); }
        InstallIssue(String message, Throwable cause) { super(message, cause); }
    }

    // Never replace a working model with an incomplete or mismatched copy.
    static void install(Context context, Uri uri, AtomicBoolean cancelled, IntConsumer progress) throws IOException {
        File folder = context.getFilesDir();
        if (new StatFs(folder.getPath()).getAvailableBytes() < SIZE + 16 * 1024 * 1024) {
            throw new InstallIssue("空き容量が不足しています。約590 MB以上の空きを確保してください。");
        }
        File temp = new File(folder, FILENAME + ".incoming");
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            long copied = 0;
            int lastProgress = 0;
            try (var input = context.getContentResolver().openInputStream(uri);
                 var stream = new FileOutputStream(temp);
                 var output = new DigestOutputStream(stream, digest)) {
                if (input == null) throw new InstallIssue("ファイルを開けません。");
                byte[] buffer = new byte[256 * 1024];
                int read;
                while ((read = input.read(buffer)) != -1) {
                    if (cancelled.get()) throw new IOException("取り消しました。");
                    copied += read;
                    if (copied > SIZE) throw new InstallIssue("指定のGGUFよりファイルサイズが大きすぎます。");
                    output.write(buffer, 0, read);
                    int percent = (int)(copied * 100 / SIZE);
                    if (percent < 100 && percent >= lastProgress + 5) {
                        progress.accept(percent);
                        lastProgress = percent;
                    }
                }
                progress.accept(100);
                stream.getFD().sync();
            }
            byte[] expected = new byte[32];
            for (int i = 0; i < expected.length; i++) expected[i] = (byte)Integer.parseInt(SHA256.substring(2*i, 2*i+2), 16);
            if (copied != SIZE || !MessageDigest.isEqual(digest.digest(), expected)) {
                throw new InstallIssue("GGUFのサイズまたはSHA-256が一致しません。");
            }
            if (cancelled.get()) throw new IOException("取り消しました。");
            Os.rename(temp.getPath(), file(context).getPath());
        } catch (ErrnoException | NoSuchAlgorithmException error) {
            throw new InstallIssue("モデルを保存できません。", error);
        } finally {
            if (temp.exists()) temp.delete();
        }
    }
}
