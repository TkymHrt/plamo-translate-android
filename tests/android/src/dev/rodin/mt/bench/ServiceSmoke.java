package dev.rodin.mt.bench;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.Messenger;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/** Run in the companion test APK's own process, with its own UID. */
public final class ServiceSmoke extends Instrumentation {
    @Override public void onCreate(Bundle args) { super.onCreate(args); start(); }

    @Override public void onStart() {
        var connected = new LinkedBlockingQueue<Messenger>();
        var responses = new LinkedBlockingQueue<Message>();
        Messenger replies = new Messenger(new Handler(Looper.getMainLooper(), msg -> {
            responses.add(Message.obtain(msg));
            return true;
        }));
        ServiceConnection connection = new ServiceConnection() {
            public void onServiceConnected(ComponentName name, IBinder binder) {
                connected.add(new Messenger(binder));
            }
            public void onServiceDisconnected(ComponentName name) {}
        };
        Bundle result = new Bundle();
        boolean bound = false;
        try {
            Intent intent = new Intent().setClassName("dev.rodin.mt", "dev.rodin.mt.TranslationService");
            bound = getTargetContext().bindService(intent, connection, Context.BIND_AUTO_CREATE);
            if (!bound) throw new AssertionError("bind failed");
            Messenger service = connected.poll(10, TimeUnit.SECONDS);
            if (service == null) throw new AssertionError("connection timeout");
            send(service, replies, 1, 1, "invalid", "test");
            expect(responses, 1, 4);
            send(service, replies, 1, 2, "ja", "A very long sentence. ".repeat(300));
            send(service, replies, 2, 2, "ja", "");
            send(service, replies, 1, 3, "ja", "Good morning.");
            String translated = expect(responses, 3, 3).getData().getString("text", "");
            if (!translated.contains("おはよう")) throw new AssertionError("wrong translation");
            send(service, replies, 1, 4, "en", "ありがとう。");
            String english = expect(responses, 4, 3).getData().getString("text", "");
            if (!english.toLowerCase(java.util.Locale.ROOT).contains("thank")) throw new AssertionError("wrong language");
            send(service, replies, 1, 5, "ja", "Good morning.");
            var repeat = expect(responses, 5, 3).getData();
            if (!repeat.getBoolean("cached") || !translated.equals(repeat.getString("text"))) {
                throw new AssertionError("cache miss");
            }
            String source = "We will take the train to the mountains in the morning. "
                    + "After lunch, we will walk along the river and return to the station before sunset.";
            String article = "stream-test-" + System.nanoTime();
            send(service, replies, 1, 6, "ja", source, article, true);
            String first = expect(responses, 6, 5).getData().getString("text", "");
            int previews = 1;
            Message message;
            while ((message = responses.poll(35, TimeUnit.SECONDS)) != null && message.what == 5) {
                if (message.arg1 != 6 || message.getData().getString("text", "").contains("\uFFFD")) {
                    throw new AssertionError("invalid preview");
                }
                previews++;
            }
            if (message == null || message.arg1 != 6 || message.what != 3 || first.isBlank() || previews < 2) {
                throw new AssertionError("incomplete stream");
            }
            String full = message.getData().getString("text", "");
            if (full.equals(first) || !full.startsWith(first)) throw new AssertionError("wrong first preview");
            send(service, replies, 1, 7, "ja", source, article, true);
            var cached = expect(responses, 7, 3).getData();
            if (!cached.getBoolean("cached") || !full.equals(cached.getString("text"))) {
                throw new AssertionError("cached incomplete text");
            }
            result.putInt("previews", previews);
            result.putString("pass", "PASS");
        } catch (Throwable error) {
            result.putString("error", error.toString());
        } finally {
            if (bound) getTargetContext().unbindService(connection);
        }
        finish(result.containsKey("pass") ? Activity.RESULT_OK : Activity.RESULT_CANCELED, result);
    }

    private static void send(Messenger service, Messenger replies, int what, int id, String to, String text)
            throws android.os.RemoteException {
        send(service, replies, what, id, to, text, "service-test", false);
    }

    private static void send(Messenger service, Messenger replies, int what, int id, String to, String text,
                             String article, boolean stream) throws android.os.RemoteException {
        Message message = Message.obtain(null, what, id, 0);
        message.replyTo = replies;
        message.getData().putString("to", to);
        message.getData().putString("from", to.equals("ja") ? "en" : "ja");
        message.getData().putString("text", text);
        message.getData().putString("article", article);
        if (stream) message.getData().putBoolean("stream", true);
        service.send(message);
    }

    private static Message expect(LinkedBlockingQueue<Message> responses, int id, int what) throws Exception {
        Message message = responses.poll(35, TimeUnit.SECONDS);
        if (message == null || message.arg1 != id || message.what != what) {
            throw new AssertionError("unexpected reply for request " + id + ": " + message);
        }
        return message;
    }
}
