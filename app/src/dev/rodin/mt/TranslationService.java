package dev.rodin.mt;

import android.app.Service;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.Messenger;
import android.os.Process;
import android.os.RemoteException;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/** One outstanding paragraph per reply channel. Request id is carried in arg1. */
public final class TranslationService extends Service {
    private static final int TRANSLATE = 1, CANCEL = 2, RESULT = 3, ERROR = 4, PREVIEW = 5;
    private static final int MAX_OUTPUT = 65536;
    private final Map<Messenger, Job> pending = new HashMap<>();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Messenger endpoint = new Messenger(new Handler(Looper.getMainLooper(), this::receive));
    private boolean bound;

    private static final class Job {
        final int id;
        final AtomicBoolean cancelled = new AtomicBoolean();
        Job(int id) { this.id = id; }
    }

    @Override public IBinder onBind(Intent intent) {
        bound = true;
        return endpoint.getBinder();
    }

    private boolean receive(Message msg) {
        Messenger client = msg.replyTo;
        if (!bound || client == null || getPackageManager().checkSignatures(Process.myUid(), msg.sendingUid)
                != PackageManager.SIGNATURE_MATCH) return true;
        Job previous = pending.get(client);
        if (msg.what == CANCEL) {
            if (previous != null && previous.id == msg.arg1) {
                previous.cancelled.set(true);
                pending.remove(client);
            }
            return true;
        }
        int id = msg.arg1;
        var data = msg.getData();
        Language from = Language.find(data.getString("from", ""), null);
        Language to = Language.find(data.getString("to"), null);
        String text = data.getString("text", "");
        String article = data.getString("article", "");
        boolean stream = data.getBoolean("stream", false);
        if (msg.what != TRANSLATE || from == null || to == null || to == Language.AUTO || from == to
                || text.isBlank() || text.length() > 32768) {
            reply(client, id, ERROR, "invalid");
            return true;
        }
        if (previous != null) previous.cancelled.set(true);
        Job job = new Job(id);
        pending.put(client, job);
        Translator.WORKER.execute(() -> {
            if (job.cancelled.get()) return;
            try {
                var form = Translator.Form.find(getSharedPreferences("MainActivity", MODE_PRIVATE).getString("form", ""));
                var cache = new ParagraphCache(this);
                var entry = article.isEmpty() ? null : cache.entry(article, from, to, form, text);
                String hit = entry == null ? null : cache.read(entry);
                if (hit != null) {
                    main.post(() -> {
                        if (pending.remove(client, job)) reply(client, id, RESULT, hit, true);
                    });
                    return;
                }
                var result = Translator.SHARED.translate(this, from, to, form, text, job.cancelled,
                        stream ? prefix -> {
                            if (prefix.length() <= MAX_OUTPUT) main.post(() -> {
                                if (pending.get(client) == job) reply(client, id, PREVIEW, prefix);
                            });
                        } : null, ignored -> {}, new TranslationStats(System.nanoTime(), null));
                if (result.truncated() || result.text.length() > MAX_OUTPUT) finish(client, job, ERROR, "length");
                else {
                    if (entry != null && !job.cancelled.get()) cache.write(entry, result.text);
                    finish(client, job, RESULT, result.text);
                }
            } catch (Exception | LinkageError failure) {
                finish(client, job, ERROR, Model.ready(this) ? "translation" : "model");
            }
        });
        return true;
    }

    private void finish(Messenger client, Job job, int what, String value) {
        main.post(() -> {
            if (pending.remove(client, job)) reply(client, job.id, what, value);
        });
    }

    private static void reply(Messenger client, int id, int what, String value) {
        reply(client, id, what, value, false);
    }

    private static void reply(Messenger client, int id, int what, String value, boolean cached) {
        Message message = Message.obtain(null, what, id, 0);
        message.getData().putBoolean("cached", cached);
        message.getData().putString(what == ERROR ? "error" : "text", value);
        try { client.send(message); } catch (RemoteException ignored) { /* reader closed */ }
    }

    @Override public boolean onUnbind(Intent intent) {
        bound = false;
        for (Job job : pending.values()) job.cancelled.set(true);
        pending.clear();
        Translator.WORKER.execute(Translator.SHARED::close);
        return false;
    }
}
