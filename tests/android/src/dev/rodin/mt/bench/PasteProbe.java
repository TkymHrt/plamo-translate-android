package dev.rodin.mt.bench;

import android.app.Activity;
import android.os.Bundle;
import android.widget.EditText;

/** Test-only clipboard destination. Runs under the bench APK's UID, not the translator's. */
public final class PasteProbe extends Activity {
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        var field = new EditText(this);
        field.setContentDescription("貼り付け先");
        field.setHint("貼り付け先");
        field.setSingleLine(false);
        setContentView(field);
        field.requestFocus();
    }
}
